package com.example.pulsetrack.workout

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.withTransaction
import kotlinx.coroutines.flow.Flow
import kotlinx.serialization.Serializable

@Serializable
data class WatchPoint(
    val time: Long,
    val bpm: Int,
)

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
data class WatchReceipt(
    val id: String,
    val warning: String? = null,
)

@Entity(tableName = "watch_receipts")
internal data class ReceiptRow(
    @PrimaryKey val id: String,
    val warning: String?,
)

@Entity(tableName = "watch_points", primaryKeys = ["workoutId", "time"])
internal data class PointRow(
    val workoutId: String,
    val time: Long,
    val bpm: Int,
)

@Entity(tableName = "watch_cancellations")
internal data class CancellationRow(
    @PrimaryKey val workoutId: String,
)

private const val MAX_BATCH_SIZE = 120
const val MAX_BPM = 300

private fun Workout.completedDetails(): List<Pair<LiftSet, String>> {
    val completed =
        lifts.flatMap { lift ->
            lift.sets.filter { it.done }.map { it to lift.exerciseId }
        }
    return completed.sortedBy { it.first.id }
}

private fun Workout.matches(other: Workout?): Boolean =
    other?.id == id && completedDetails() == other.completedDetails()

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

    @Query("SELECT * FROM workouts WHERE id=:id")
    suspend fun workout(id: String): WorkoutRow?

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun cancel(row: CancellationRow)

    @Query("SELECT EXISTS(SELECT 1 FROM watch_cancellations WHERE workoutId=:id)")
    suspend fun cancelled(id: String): Boolean

    @Query("DELETE FROM watch_points WHERE workoutId=:id")
    suspend fun clear(id: String)
}

class WearStore(
    private val db: WorkoutDatabase,
) {
    private val training = RoomWorkoutStore(db)
    private val dao = db.watchDao()

    fun points(id: String) = dao.points(id)

    suspend fun accept(command: WatchCommand): WatchReceipt =
        db.withTransaction {
            dao.receipt(command.id)?.let { return@withTransaction WatchReceipt(it.id, it.warning) }
            val warning = process(command)
            dao.confirm(ReceiptRow(command.id, warning))
            WatchReceipt(command.id, warning)
        }

    private suspend fun process(command: WatchCommand): String? {
        if (dao.cancelled(command.workoutId)) return "Тренировка отменена на телефоне"
        val row = dao.workout(command.workoutId)
        return when {
            row?.kind == WorkoutKind.TEMPLATE -> "На телефоне найден только шаблон"
            command.action == WatchAction.PULSE -> acceptPulse(command, row)
            row?.kind == WorkoutKind.HISTORY -> checkHistory(command, row)
            else -> applyAction(command)
        }
    }

    private suspend fun acceptPulse(
        command: WatchCommand,
        row: WorkoutRow?,
    ): String? {
        // Standalone samples can arrive before FINISH creates a separate history entry.
        if (row == null && !command.standalone) return "Тренировка не найдена на телефоне"
        require(command.samples.size <= MAX_BATCH_SIZE)
        dao.add(command.samples.filter { it.bpm in 1..MAX_BPM }.map { PointRow(command.workoutId, it.time, it.bpm) })
        return null
    }

    private suspend fun checkHistory(
        command: WatchCommand,
        row: WorkoutRow,
    ): String? =
        when {
            command.action != WatchAction.FINISH -> "Тренировка уже завершена на телефоне"
            training.reader.readWorkout(row).matches(command.snapshot) -> null
            else -> "Подходы отличаются. В журнале сохранена версия телефона"
        }

    private suspend fun applyAction(command: WatchCommand): String? {
        val current = training.reader.readCurrent()
        if (current == null || current.id != command.workoutId) {
            return standalone(command, current)
        }
        return when (command.action) {
            WatchAction.START -> {
                if (current.startedAt == null && current.lifts.isNotEmpty() && current.name.isNotBlank()) {
                    training.saveCurrent(current.copy(startedAt = command.time))
                }
                null
            }

            WatchAction.COMPLETE -> complete(command, current)
            WatchAction.SKIP -> {
                if (current.restSetId == command.setId) {
                    training.saveCurrent(current.copy(restUntil = null, restSetId = null))
                }
                null
            }

            WatchAction.FINISH -> finish(command, current)
            WatchAction.PULSE -> error("Expected workout action")
        }
    }

    private suspend fun standalone(
        command: WatchCommand,
        current: Workout?,
    ): String? {
        val changed = "План на телефоне изменился. Проверьте журнал"
        val snapshot = command.snapshot ?: return changed
        return when {
            !command.standalone || snapshot.id != command.workoutId -> changed
            snapshot.startedAt == null || snapshot.lifts.singleOrNull()?.exerciseId != "squat" -> changed
            command.action == WatchAction.START && current == null && snapshot.finishedAt == null -> {
                training.seed()
                training.saveCurrent(snapshot)
                null
            }

            command.action == WatchAction.FINISH && snapshot.finishedAt != null && snapshot.completedSets > 0 -> {
                training.seed()
                training.archive(snapshot)
                "Тренировка часов сохранена отдельно"
            }

            else -> changed
        }
    }

    private suspend fun complete(
        command: WatchCommand,
        current: Workout,
    ): String? {
        val set = current.lifts.firstNotNullOfOrNull { lift -> lift.sets.find { it.id == command.setId } }
        return when {
            set == null -> "Подход удалён на телефоне"
            current.startedAt == null -> "Сначала запустите тренировку"
            else -> {
                if (!set.done) training.saveCurrent(current.completeKeepingRest(set.id, command.time))
                null
            }
        }
    }

    private fun Workout.completeKeepingRest(
        id: String,
        time: Long,
    ): Workout {
        val updated = toggleSet(id, time)
        return if ((restUntil ?: 0) > (updated.restUntil ?: 0)) {
            updated.copy(restUntil = restUntil, restSetId = restSetId)
        } else {
            updated
        }
    }

    private suspend fun finish(
        command: WatchCommand,
        current: Workout,
    ): String? =
        when {
            current.startedAt == null || current.completedSets == 0 -> "Проверьте подходы на телефоне"
            !current.matches(command.snapshot) -> "Подходы отличаются. Завершите на телефоне"
            else -> {
                training.finish(current.finishAt(command.time))
                null
            }
        }
}
