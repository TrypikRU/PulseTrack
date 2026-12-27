package com.example.pulsetrack.workout

import androidx.room.withTransaction
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

class RoomWorkoutStore(private val db: WorkoutDatabase) : WorkoutStore {
    private val dao = db.workoutDao()
    private val outbox = db.syncDao()

    // Все четыре таблицы читаем одним снимком, включая переход тренировки в историю.
    override val data: Flow<TrainingData> = db.invalidationTracker
        .createFlow("exercises", "workouts", "lifts", "lift_sets")
        .map { db.withTransaction { readData() } }
        .distinctUntilChanged()

    override suspend fun seed() = dao.seed(exerciseCatalog.map { it.toRow() })

    override suspend fun replaceCurrent(expected: Workout?, replacement: Workout?): Boolean =
        db.withTransaction {
            if (readData().current != expected) return@withTransaction false
            when {
                replacement == null -> discardCurrent()
                replacement.finishedAt != null -> finish(replacement)
                else -> saveCurrent(replacement)
            }
            true
        }

    override suspend fun saveExercise(exercise: Exercise) = db.withTransaction {
        dao.saveExercise(exercise.toRow())
        outbox.enqueue("exercise", exercise.id, syncJson.encodeToString(exercise))
    }

    override suspend fun saveCurrent(workout: Workout) = db.withTransaction {
        dao.discardCurrent()
        insert(workout, WorkoutKind.CURRENT)
    }

    override suspend fun discardCurrent() = db.withTransaction {
        dao.workouts().firstOrNull { it.kind == WorkoutKind.CURRENT }?.let { db.watchDao().clear(it.id) }
        dao.discardCurrent()
    }

    override suspend fun saveTemplate(workout: Workout) = db.withTransaction {
        dao.deleteWorkout(workout.id, WorkoutKind.TEMPLATE)
        insert(workout, WorkoutKind.TEMPLATE)
        outbox.enqueue("template", workout.id, syncJson.encodeToString(workout))
    }

    override suspend fun deleteTemplate(id: String) = db.withTransaction {
        dao.deleteWorkout(id, WorkoutKind.TEMPLATE)
        outbox.enqueue("template", id, null)
    }

    override suspend fun finish(workout: Workout) = db.withTransaction {
        requireNotNull(workout.finishedAt)
        dao.discardCurrent()
        archive(workout)
    }

    internal suspend fun archive(workout: Workout) {
        insert(workout, WorkoutKind.HISTORY)
        outbox.enqueue("workout", workout.id, syncJson.encodeToString(workout))
    }

    internal suspend fun insert(workout: Workout, kind: WorkoutKind) {
        dao.insertWorkout(
            WorkoutRow(
                workout.id, kind, workout.name, workout.startedAt, workout.finishedAt,
                workout.restUntil, workout.restSetId,
            ),
        )
        dao.insertLifts(workout.lifts.mapIndexed { index, lift ->
            LiftRow(lift.id, workout.id, index, lift.exerciseId, lift.restSeconds)
        })
        dao.insertSets(workout.lifts.flatMap { lift ->
            lift.sets.mapIndexed { index, set ->
                SetRow(set.id, lift.id, index, set.reps, set.kg, set.done)
            }
        })
    }

    internal suspend fun readData(): TrainingData {
        val sets = dao.sets().groupBy({ it.liftId }) { LiftSet(it.id, it.reps, it.kg, it.done) }
        val lifts = dao.lifts().groupBy({ it.workoutId }) {
            Lift(it.id, it.exerciseId, it.restSeconds, sets[it.id].orEmpty())
        }
        val workouts = dao.workouts().groupBy({ it.kind }) {
            Workout(
                it.id, it.name, lifts[it.id].orEmpty(), it.startedAt, it.finishedAt,
                it.restUntil, it.restSetId,
            )
        }
        return TrainingData(
            exercises = dao.exercises().map {
                Exercise(it.id, it.name, it.muscle, it.equipment, it.favorite, it.custom)
            },
            current = workouts[WorkoutKind.CURRENT]?.single(),
            templates = workouts[WorkoutKind.TEMPLATE].orEmpty(),
            history = workouts[WorkoutKind.HISTORY].orEmpty(),
        )
    }
}

internal fun Exercise.toRow() = ExerciseRow(id, name, muscle, equipment, favorite, custom)
