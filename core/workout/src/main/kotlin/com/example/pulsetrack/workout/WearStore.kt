package com.example.pulsetrack.workout

import androidx.room.*
import kotlinx.coroutines.flow.Flow
import kotlinx.serialization.Serializable

@Serializable
data class WatchPoint(val time: Long, val bpm: Int)

@Serializable
enum class WatchAction { START, COMPLETE, SKIP, FINISH, PULSE }

// Commands describe an intended state. A repeated completion must never undo a set.
@Serializable
data class WatchCommand(
    val id: String,
    val workoutId: String,
    val action: WatchAction,
    val time: Long,
    val setId: String? = null,
    val samples: List<WatchPoint> = emptyList(),
    val snapshot: Workout? = null,
    val standalone: Boolean = false,
)

@Serializable
data class PhonePlan(
    val current: Workout? = null,
    val names: Map<String, String> = emptyMap(),
    val latest: Workout? = null,
)

@Serializable
data class WatchReceipt(val id: String, val warning: String? = null)

@Entity(tableName = "watch_receipts")
internal data class ReceiptRow(@PrimaryKey val id: String, val warning: String?)

@Entity(tableName = "watch_points", primaryKeys = ["workoutId", "time"])
internal data class PointRow(val workoutId: String, val time: Long, val bpm: Int)

@Dao
internal interface WatchDao {
    @Query("SELECT * FROM watch_receipts WHERE id = :id")
    suspend fun receipt(id: String): ReceiptRow?

    @Insert
    suspend fun confirm(value: ReceiptRow)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun add(rows: List<PointRow>)

    @Query("SELECT time, bpm FROM watch_points WHERE workoutId=:id ORDER BY time")
    fun points(id: String): Flow<List<WatchPoint>>

    @Query("SELECT EXISTS(SELECT 1 FROM workouts WHERE id=:id AND kind='HISTORY')")
    suspend fun finished(id: String): Boolean

    @Query("DELETE FROM watch_points WHERE workoutId=:id")
    suspend fun clear(id: String)
}

class WearStore(private val db: WorkoutDatabase) {
    private val training = RoomWorkoutStore(db)
    private val dao = db.watchDao()
    fun points(id: String) = dao.points(id)

    suspend fun accept(command: WatchCommand): WatchReceipt = db.withTransaction {
        dao.receipt(command.id)?.let { return@withTransaction WatchReceipt(it.id, it.warning) }
        val warning = if (command.action == WatchAction.PULSE) {
            require(command.samples.size <= 120)
            dao.add(command.samples.filter { it.bpm in 1..300 }.map { PointRow(command.workoutId, it.time, it.bpm) })
            null
        } else applyAction(command)
        dao.confirm(ReceiptRow(command.id, warning))
        WatchReceipt(command.id, warning)
    }

    private suspend fun applyAction(command: WatchCommand): String? {
        val id = command.workoutId
        if (dao.finished(id)) return if (command.action == WatchAction.FINISH) null else "Тренировка уже завершена на телефоне"
        val current = training.readData().current
        if (current?.id != id) {
            val snapshot = command.snapshot
            if (command.standalone && snapshot?.id == id && snapshot.startedAt != null &&
                snapshot.lifts.size == 1 && snapshot.lifts.single().exerciseId == "squat") {
                training.seed()
                if (command.action == WatchAction.START && current == null && snapshot.finishedAt == null) {
                    training.saveCurrent(snapshot)
                    return null
                }
                if (command.action == WatchAction.FINISH && snapshot.finishedAt != null && snapshot.completedSets > 0) {
                    training.archive(snapshot)
                    return "Тренировка часов сохранена отдельно"
                }
            }
            return "План на телефоне изменился. Проверьте журнал"
        }
        when (command.action) {
            WatchAction.START -> {
                if (current.startedAt == null && current.lifts.isNotEmpty() && current.name.isNotBlank()) {
                    training.saveCurrent(current.copy(startedAt = command.time))
                }
            }
            WatchAction.COMPLETE -> {
                val owner = current.lifts.firstOrNull { lift -> lift.sets.any { it.id == command.setId } }
                    ?: return "Подход удалён на телефоне"
                if (current.startedAt == null) return "Сначала запустите тренировку"
                val set = owner.sets.first { it.id == command.setId }
                if (!set.done) {
                    val updated = current.toggleSet(set.id, command.time)
                    val keepRest = (current.restUntil ?: 0) > (updated.restUntil ?: 0)
                    training.saveCurrent(if (keepRest) updated.copy(restUntil = current.restUntil,
                        restSetId = current.restSetId) else updated)
                }
            }
            WatchAction.SKIP -> if (current.restSetId == command.setId) {
                training.saveCurrent(current.copy(restUntil = null, restSetId = null))
            }
            WatchAction.FINISH -> {
                if (current.startedAt == null || current.completedSets == 0) return "Проверьте подходы на телефоне"
                val expected = command.snapshot?.lifts?.flatMap { it.sets }?.filter { it.done }?.map { it.id }?.toSet()
                val actual = current.lifts.flatMap { it.sets }.filter { it.done }.map { it.id }.toSet()
                if (actual != expected) return "Подходы отличаются. Завершите на телефоне"
                training.finish(current.finishAt(command.time))
            }
            WatchAction.PULSE -> error("Expected workout action")
        }
        return null
    }
}
