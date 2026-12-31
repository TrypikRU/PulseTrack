package com.example.pulsetrack.workout

import androidx.room.withTransaction
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

class RoomWorkoutStore(
    private val db: WorkoutDatabase,
) : WorkoutStore {
    private val dao = db.workoutDao()
    private val outbox = db.syncDao()

    val currentSession: Flow<Workout?> =
        db.invalidationTracker
            .createFlow("workouts", "lifts", "lift_sets")
            .map { db.withTransaction { readCurrent() } }
            .distinctUntilChanged()

    val watchPlan: Flow<PhonePlan> =
        db.invalidationTracker
            .createFlow("exercises", "workouts", "lifts", "lift_sets")
            .map { db.withTransaction { readWatchPlan() } }
            .distinctUntilChanged()

    // Все четыре таблицы читаем одним снимком, включая переход тренировки в историю.
    override val data: Flow<TrainingData> =
        db.invalidationTracker
            .createFlow("exercises", "workouts", "lifts", "lift_sets")
            .map { db.withTransaction { readData() } }
            .distinctUntilChanged()

    override suspend fun seed() = dao.seed(exerciseCatalog.map { it.toRow() })

    override suspend fun replaceCurrent(
        expected: Workout?,
        replacement: Workout?,
    ): Boolean =
        db.withTransaction {
            if (readCurrent() != expected) return@withTransaction false
            if (expected != null) {
                if (replacement?.id != expected.id) db.watchDao().cancelWatchSession(expected.id)
                dao.deleteWorkout(expected.id, WorkoutKind.CURRENT)
            }
            when {
                replacement == null -> Unit
                replacement.finishedAt != null -> archive(replacement)
                else -> insert(replacement, WorkoutKind.CURRENT)
            }
            true
        }

    override suspend fun saveExercise(exercise: Exercise) =
        db.withTransaction {
            dao.saveExercise(exercise.toRow())
            outbox.enqueue("exercise", exercise.id, syncJson.encodeToString(exercise))
        }

    override suspend fun saveCurrent(workout: Workout) =
        db.withTransaction {
            val previous = dao.currentRows().firstOrNull()
            if (previous != null && previous.id != workout.id) db.watchDao().cancelWatchSession(previous.id)
            dao.discardCurrent()
            insert(workout, WorkoutKind.CURRENT)
        }

    override suspend fun discardCurrent() =
        db.withTransaction {
            dao.currentRows().firstOrNull()?.let { db.watchDao().cancelWatchSession(it.id) }
            dao.discardCurrent()
        }

    override suspend fun saveTemplate(workout: Workout) =
        db.withTransaction {
            dao.deleteWorkout(workout.id, WorkoutKind.TEMPLATE)
            insert(workout, WorkoutKind.TEMPLATE)
            outbox.enqueue("template", workout.id, syncJson.encodeToString(workout))
        }

    override suspend fun deleteTemplate(id: String) =
        db.withTransaction {
            dao.deleteWorkout(id, WorkoutKind.TEMPLATE)
            outbox.enqueue("template", id, null)
        }

    override suspend fun finish(workout: Workout) =
        db.withTransaction {
            requireNotNull(workout.finishedAt)
            dao.discardCurrent()
            archive(workout)
        }

    internal suspend fun archive(workout: Workout) {
        insert(workout, WorkoutKind.HISTORY)
        outbox.enqueue("workout", workout.id, syncJson.encodeToString(workout))
    }

    internal suspend fun insert(
        workout: Workout,
        kind: WorkoutKind,
    ) {
        dao.insertWorkout(
            WorkoutRow(
                workout.id,
                kind,
                workout.name,
                workout.startedAt,
                workout.finishedAt,
                workout.restUntil,
                workout.restSetId,
            ),
        )
        dao.insertLifts(
            workout.lifts.mapIndexed { index, lift ->
                LiftRow(lift.id, workout.id, index, lift.exerciseId, lift.restSeconds)
            },
        )
        dao.insertSets(
            workout.lifts.flatMap { lift ->
                lift.sets.mapIndexed { index, set ->
                    SetRow(set.id, lift.id, index, set.reps, set.kg, set.done)
                }
            },
        )
    }

    // Call inside the same transaction as the subsequent phone or watch update.
    internal suspend fun readCurrent(): Workout? {
        val row = dao.currentRows().ifEmpty { return null }.single()
        return readWorkout(row)
    }

    private suspend fun readWatchPlan(): PhonePlan {
        val current = readCurrent()
        val latest = dao.latestHistory()?.let { readWorkout(it) }
        val ids = listOfNotNull(current?.id, latest?.id)
        val names = if (ids.isEmpty()) emptyMap() else dao.exerciseNames(ids).associate { it.id to it.name }
        return PhonePlan(current, names, latest)
    }

    internal suspend fun readWorkout(row: WorkoutRow): Workout {
        val sets = dao.workoutSets(row.id).byLift()
        return row.toWorkout(dao.workoutLifts(row.id).map { it.toLift(sets) })
    }

    private fun List<SetRow>.byLift() = groupBy({ it.liftId }) { LiftSet(it.id, it.reps, it.kg, it.done) }

    private fun LiftRow.toLift(sets: Map<String, List<LiftSet>>) = Lift(id, exerciseId, restSeconds, sets[id].orEmpty())

    private fun WorkoutRow.toWorkout(lifts: List<Lift>) =
        Workout(id, name, lifts, startedAt, finishedAt, restUntil, restSetId)

    internal suspend fun readData(): TrainingData {
        val sets = dao.sets().byLift()
        val lifts = dao.lifts().groupBy({ it.workoutId }) { it.toLift(sets) }
        val workouts =
            dao.workouts().groupBy({ it.kind }) {
                it.toWorkout(lifts[it.id].orEmpty())
            }
        return TrainingData(
            exercises =
                dao.exercises().map {
                    Exercise(it.id, it.name, it.muscle, it.equipment, it.favorite, it.custom)
                },
            current = workouts[WorkoutKind.CURRENT]?.single(),
            templates = workouts[WorkoutKind.TEMPLATE].orEmpty(),
            history = workouts[WorkoutKind.HISTORY].orEmpty(),
        )
    }
}

internal fun Exercise.toRow() = ExerciseRow(id, name, muscle, equipment, favorite, custom)

private suspend fun WatchDao.cancelWatchSession(id: String) {
    // A delayed standalone FINISH could otherwise recreate the discarded session.
    cancel(CancellationRow(id))
    clear(id)
}
