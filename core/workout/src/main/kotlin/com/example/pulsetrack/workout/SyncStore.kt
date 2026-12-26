package com.example.pulsetrack.workout

import androidx.room.withTransaction
import java.util.UUID
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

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
data class Change(val kind: String, val id: String, val version: Long, val payload: String?)

data class QueueState(
    val pending: Int = 0,
    val conflicts: List<SyncConflict> = emptyList(),
    val lastSuccess: Long? = null,
    val revision: Long = 0,
)

data class SyncConflict(val kind: String, val id: String, val local: String?, val remote: String?)

class SyncStore(private val db: WorkoutDatabase) {
    private val dao = db.syncDao()
    private val training = RoomWorkoutStore(db)

    val state: Flow<QueueState> = db.invalidationTracker
        .createFlow("sync_operations", "sync_metadata")
        .map {
            db.withTransaction {
                val metadata = dao.metadata() ?: SyncMetadata()
                QueueState(
                    pending = dao.pending(),
                    conflicts = dao.conflicts().map { SyncConflict(it.kind, it.id, it.payload, it.remote) },
                    lastSuccess = metadata.lastSuccess,
                    revision = metadata.revision,
                )
            }
        }
        .distinctUntilChanged()

    suspend fun bind(accountId: String): Boolean = db.withTransaction {
        require(accountId.isNotBlank())
        val metadata = dao.metadata() ?: SyncMetadata()
        if (metadata.accountId != null) return@withTransaction metadata.accountId == accountId

        val data = training.readData()
        dao.bootstrap(buildList {
            data.exercises.filter { it.custom || it.favorite }.forEach {
                add(SyncOperation("exercise", it.id, dirty = true, payload = syncJson.encodeToString(it)))
            }
            data.templates.forEach {
                add(SyncOperation("template", it.id, dirty = true, payload = syncJson.encodeToString(it)))
            }
            data.history.forEach {
                add(SyncOperation("workout", it.id, dirty = true, payload = syncJson.encodeToString(it)))
            }
        })
        dao.saveMetadata(metadata.copy(accountId = accountId, revision = metadata.revision + 1))
        true
    }

    suspend fun next(): Push? = db.withTransaction {
        val row = dao.next() ?: return@withTransaction null
        if (row.operationId != null) return@withTransaction row.request()
        val sending = row.copy(operationId = UUID.randomUUID().toString(), sentPayload = row.payload)
        dao.save(sending)
        sending.request()
    }

    suspend fun ack(push: Push, change: Change) = db.withTransaction {
        val row = outstanding(push, change) ?: return@withTransaction
        require(change.payload == push.payload)
        val clean = SyncOperation(row.kind, row.id, change.version)
        dao.save(if (row.payload == push.payload) clean else clean.copy(dirty = true, payload = row.payload))
    }

    suspend fun conflict(push: Push, change: Change) = db.withTransaction {
        val row = outstanding(push, change) ?: return@withTransaction
        dao.save(
            if (row.payload == change.payload) SyncOperation(row.kind, row.id, change.version)
            else row.withConflict(change),
        )
    }

    private suspend fun outstanding(push: Push, change: Change): SyncOperation? {
        require(change.id == push.id && change.kind == push.kind && change.version > push.baseVersion)
        val row = dao.find(push.kind, push.id) ?: return null
        return row.takeIf { it.operationId == push.operationId && it.request() == push }
    }

    private fun SyncOperation.withConflict(change: Change) = copy(
        version = change.version,
        operationId = null,
        sentPayload = null,
        conflicted = true,
        remote = change.payload,
    )

    suspend fun cursor(): Long = dao.metadata()?.cursor ?: 0L

    suspend fun apply(changes: List<Change>) = db.withTransaction {
        if (changes.isEmpty()) return@withTransaction
        val metadata = checkNotNull(dao.metadata())
        // A workout may reference a catalog exercise before the first UI seed,
        // or a custom exercise from another page of the same download.
        training.seed()
        val latest = changes.groupBy { it.kind to it.id }.values.map { group -> group.maxBy { it.version } }
        for (change in latest.sortedBy { it.kind != "exercise" }) {
            val row = dao.find(change.kind, change.id) ?: SyncOperation(change.kind, change.id)
            if (change.version <= row.version) continue
            check(row.operationId == null)
            if (row.conflicted || (row.dirty && row.payload != change.payload)) {
                dao.save(row.withConflict(change))
            } else {
                install(change)
                dao.save(SyncOperation(change.kind, change.id, change.version))
            }
        }
        dao.saveMetadata(metadata.copy(cursor = maxOf(metadata.cursor, changes.maxOf { it.version })))
    }

    suspend fun resolve(conflict: SyncConflict, keepLocal: Boolean): Boolean = db.withTransaction {
        val (kind, id, local, remote) = conflict
        val row = dao.find(kind, id) ?: return@withTransaction false
        if (!row.conflicted || row.payload != local || row.remote != remote) return@withTransaction false
        val clean = SyncOperation(kind, id, row.version)
        if (keepLocal) {
            dao.save(clean.copy(dirty = true, payload = row.payload))
        } else {
            install(Change(kind, id, row.version, row.remote))
            dao.save(clean)
        }
        val metadata = checkNotNull(dao.metadata())
        dao.saveMetadata(metadata.copy(revision = metadata.revision + 1))
        true
    }

    private suspend fun install(change: Change) {
        val dao = db.workoutDao()
        when (change.kind) {
            "exercise" -> {
                val exercise = syncJson.decodeFromString<Exercise>(requireNotNull(change.payload))
                require(exercise.id == change.id)
                dao.saveExercise(exercise.toRow())
            }
            "template", "workout" -> {
                val template = change.kind == "template"
                val kind = if (template) WorkoutKind.TEMPLATE else WorkoutKind.HISTORY
                require(template || change.payload != null)
                dao.deleteWorkout(change.id, kind)
                change.payload?.let {
                    val workout = syncJson.decodeFromString<Workout>(it)
                    require(workout.id == change.id && (workout.finishedAt == null) == template)
                    training.insert(workout, kind)
                }
            }
            else -> error("Unknown sync kind")
        }
    }

    suspend fun completed(time: Long) = db.withTransaction {
        dao.saveMetadata(checkNotNull(dao.metadata()).copy(lastSuccess = time))
    }
}
