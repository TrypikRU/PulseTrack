package com.example.pulsetrack.workout

import android.database.sqlite.SQLiteConstraintException
import androidx.room.withTransaction
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.util.UUID

internal val syncJson = Json { encodeDefaults = true }

@Serializable
data class Push(
    val operationId: String,
    val kind: String,
    val id: String,
    val baseVersion: Long,
    val payload: String?,
)

@Serializable
data class Change(
    val kind: String,
    val id: String,
    val version: Long,
    val payload: String?,
)

data class QueueState(
    val pending: Int = 0,
    val conflicts: List<SyncConflict> = emptyList(),
    val lastSuccess: Long? = null,
    val revision: Long = 0,
    val deferredDownloads: Int = 0,
    val deferredUploads: Int = 0,
)

data class SyncConflict(
    val kind: String,
    val id: String,
    val local: String?,
    val remote: String?,
)

class SyncStore(
    private val db: WorkoutDatabase,
) {
    private val dao = db.syncDao()
    private val training = RoomWorkoutStore(db)
    private val incoming = RemoteChanges(db, training)

    val state: Flow<QueueState> =
        db.invalidationTracker
            .createFlow("sync_operations", "sync_metadata")
            .map {
                db.withTransaction {
                    val metadata = dao.metadata() ?: SyncMetadata()
                    val deferred = dao.deferred()
                    QueueState(
                        pending = dao.pending(),
                        conflicts = dao.conflicts().map { SyncConflict(it.kind, it.id, it.payload, it.remote) },
                        lastSuccess = metadata.lastSuccess,
                        revision = metadata.revision,
                        deferredDownloads = deferred.count { !it.dirty },
                        deferredUploads = deferred.count { it.dirty },
                    )
                }
            }.distinctUntilChanged()

    suspend fun bind(accountId: String): Boolean =
        db.withTransaction {
            require(accountId.isNotBlank())
            val metadata = dao.metadata() ?: SyncMetadata()
            if (metadata.accountId != null) return@withTransaction metadata.accountId == accountId

            val data = training.reader.readData()
            dao.bootstrap(
                buildList {
                    data.exercises.filter { it.custom || it.favorite }.forEach {
                        add(SyncOperation("exercise", it.id, dirty = true, payload = syncJson.encodeToString(it)))
                    }
                    data.templates.forEach {
                        add(SyncOperation("template", it.id, dirty = true, payload = syncJson.encodeToString(it)))
                    }
                    data.history.forEach {
                        add(SyncOperation("workout", it.id, dirty = true, payload = syncJson.encodeToString(it)))
                    }
                },
            )
            dao.saveMetadata(metadata.copy(accountId = accountId, revision = metadata.revision + 1))
            true
        }

    suspend fun prepareUploads(onlyPending: Boolean = false): Boolean =
        db.withTransaction {
            if (onlyPending && dao.next() == null) return@withTransaction false
            dao.retryUploads()
            true
        }

    // HTTP 422 is definitive for this payload. A newer edit can be sent immediately.
    suspend fun reject(push: Push) =
        db.withTransaction {
            val row = dao.find(push.kind, push.id) ?: return@withTransaction
            if (row.operationId != push.operationId || row.request() != push) return@withTransaction
            dao.save(row.copy(operationId = null, sentPayload = null, deferred = row.payload == push.payload))
        }

    suspend fun next(): Push? =
        db.withTransaction {
            val row = dao.next() ?: return@withTransaction null
            if (row.operationId != null) return@withTransaction row.request()
            val sending = row.copy(operationId = UUID.randomUUID().toString(), sentPayload = row.payload)
            dao.save(sending)
            sending.request()
        }

    suspend fun ack(
        push: Push,
        change: Change,
    ) = db.withTransaction {
        val row = dao.outstanding(push, change) ?: return@withTransaction
        require(change.payload == push.payload)
        val clean = SyncOperation(row.kind, row.id, change.version)
        dao.save(if (row.payload == push.payload) clean else clean.copy(dirty = true, payload = row.payload))
    }

    suspend fun conflict(
        push: Push,
        change: Change,
    ) = db.withTransaction {
        val row = dao.outstanding(push, change) ?: return@withTransaction
        dao.save(
            if (row.payload == change.payload) {
                SyncOperation(row.kind, row.id, change.version)
            } else {
                row.withConflict(change)
            },
        )
    }

    suspend fun cursor(): Long = dao.metadata()?.cursor ?: 0L

    suspend fun apply(changes: List<Change>) = incoming.apply(changes)

    suspend fun resolve(
        conflict: SyncConflict,
        keepLocal: Boolean,
    ): Boolean =
        db.withTransaction {
            val kind = conflict.kind
            val id = conflict.id
            val row = dao.find(kind, id) ?: return@withTransaction false
            if (!row.conflicted ||
                row.payload != conflict.local ||
                row.remote != conflict.remote
            ) {
                return@withTransaction false
            }
            val clean = SyncOperation(kind, id, row.version)
            if (keepLocal) {
                dao.save(clean.copy(dirty = true, payload = row.payload))
            } else {
                incoming.install(Change(kind, id, row.version, row.remote))
                dao.save(clean)
            }
            val metadata = checkNotNull(dao.metadata())
            dao.saveMetadata(metadata.copy(revision = metadata.revision + 1))
            true
        }

    suspend fun completed(time: Long) =
        db.withTransaction {
            dao.saveMetadata(checkNotNull(dao.metadata()).copy(lastSuccess = time))
        }
}

private suspend fun SyncDao.outstanding(
    push: Push,
    change: Change,
): SyncOperation? {
    require(change.id == push.id && change.kind == push.kind && change.version > push.baseVersion)
    val row = find(push.kind, push.id) ?: return null
    return row.takeIf { it.operationId == push.operationId && it.request() == push }
}

private fun SyncOperation.withConflict(change: Change) =
    copy(
        version = change.version,
        operationId = null,
        sentPayload = null,
        conflicted = true,
        deferred = false,
        remote = change.payload,
    )

private class RemoteChanges(
    private val db: WorkoutDatabase,
    private val training: RoomWorkoutStore,
) {
    private val dao = db.syncDao()

    suspend fun apply(changes: List<Change>) {
        val deferred = dao.deferred().filterNot { it.dirty }.map { Change(it.kind, it.id, it.version, it.remote) }
        if (changes.isEmpty() && deferred.isEmpty()) return
        checkNotNull(dao.metadata())
        training.seed()
        val latest =
            (changes + deferred)
                .groupBy { it.kind to it.id }
                .values
                .map { group -> group.maxBy { it.version } }
                .sortedBy { it.kind != "exercise" }
        applyBatch(latest)
        // After interruption, replay skips already committed versions. Never advance on storage failure.
        val version = changes.maxOfOrNull { it.version } ?: return
        db.withTransaction {
            val metadata = checkNotNull(dao.metadata())
            if (version > metadata.cursor) dao.saveMetadata(metadata.copy(cursor = version))
        }
    }

    private class InvalidRecord(
        cause: Exception,
    ) : Exception(cause)

    // Keep the normal path batched. Roll back the failed replacement before isolating a bad record.
    private suspend fun applyBatch(batch: List<Change>) {
        try {
            db.withTransaction { batch.forEach { applyOne(it, defer = false) } }
        } catch (_: InvalidRecord) {
            if (batch.size == 1) {
                db.withTransaction { applyOne(batch.single(), defer = true) }
            } else {
                val middle = batch.size / 2
                applyBatch(batch.subList(0, middle))
                applyBatch(batch.subList(middle, batch.size))
            }
        }
    }

    private suspend fun applyOne(
        change: Change,
        defer: Boolean,
    ) {
        val row = dao.find(change.kind, change.id) ?: SyncOperation(change.kind, change.id)
        val retry = row.deferred && !row.dirty
        if (change.version < row.version || (change.version == row.version && !retry)) return
        check(row.operationId == null)
        val clean = SyncOperation(change.kind, change.id, change.version)
        if (row.conflicted || (row.dirty && row.payload != change.payload)) {
            dao.save(row.withConflict(change))
        } else if (defer) {
            dao.save(clean.copy(deferred = true, remote = change.payload))
        } else {
            try {
                install(change)
            } catch (e: SQLiteConstraintException) {
                throw InvalidRecord(e)
            } catch (e: IllegalArgumentException) {
                throw InvalidRecord(e)
            }
            dao.save(clean)
        }
    }

    suspend fun install(change: Change) {
        val workouts = db.workoutDao()
        when (change.kind) {
            "exercise" -> {
                val exercise = syncJson.decodeFromString<Exercise>(requireNotNull(change.payload))
                require(exercise.id == change.id)
                workouts.saveExercise(exercise.toRow())
            }
            "template", "workout" -> {
                val template = change.kind == "template"
                val kind = if (template) WorkoutKind.TEMPLATE else WorkoutKind.HISTORY
                require(template || change.payload != null)
                workouts.deleteWorkout(change.id, kind)
                change.payload?.let {
                    val workout = syncJson.decodeFromString<Workout>(it)
                    require(workout.id == change.id && (workout.finishedAt == null) == template)
                    training.insert(workout, kind)
                }
            }
            else -> throw IllegalArgumentException("Unknown sync kind")
        }
    }
}
