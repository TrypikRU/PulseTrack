package com.example.pulsetrack.workout

internal class WorkoutReader(
    private val dao: WorkoutQueries,
) {
    // Call inside the same transaction as the subsequent phone or watch update.
    suspend fun readCurrent(): Workout? {
        val row = dao.currentRows().ifEmpty { return null }.single()
        return readWorkout(row)
    }

    suspend fun readWatchPlan(): PhonePlan {
        val current = readCurrent()
        val latest = dao.latestHistory()?.let { readWorkout(it) }
        val ids = listOfNotNull(current?.id, latest?.id)
        val names = if (ids.isEmpty()) emptyMap() else dao.exerciseNames(ids).associate { it.id to it.name }
        return PhonePlan(current, names, latest)
    }

    suspend fun readWorkout(row: WorkoutRow): Workout {
        val sets = dao.workoutSets(row.id).byLift()
        return row.toWorkout(dao.workoutLifts(row.id).map { it.toLift(sets) })
    }

    private fun List<SetRow>.byLift() = groupBy({ it.liftId }) { LiftSet(it.id, it.reps, it.kg, it.done) }

    private fun LiftRow.toLift(sets: Map<String, List<LiftSet>>) = Lift(id, exerciseId, restSeconds, sets[id].orEmpty())

    private fun WorkoutRow.toWorkout(lifts: List<Lift>) =
        Workout(id, name, lifts, startedAt, finishedAt, restUntil, restSetId)

    suspend fun readData(): TrainingData {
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
