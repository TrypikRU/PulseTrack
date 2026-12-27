package com.example.pulsetrack.workout

import java.util.UUID
import java.util.Locale
import java.math.BigDecimal
import kotlinx.coroutines.flow.Flow
import kotlinx.serialization.Serializable

private fun newId() = UUID.randomUUID().toString()

@Serializable
data class Exercise(
    val id: String = newId(),
    val name: String,
    val muscle: String,
    val equipment: String,
    val favorite: Boolean = false,
    val custom: Boolean = false,
)

@Serializable
data class LiftSet(
    val id: String = newId(),
    val reps: Int = 10,
    val kg: Double = 0.0,
    val done: Boolean = false,
)

@Serializable
data class Lift(
    val id: String = newId(),
    val exerciseId: String,
    val restSeconds: Int = 90,
    val sets: List<LiftSet> = listOf(LiftSet()),
)

@Serializable
data class Workout(
    val id: String = newId(),
    val name: String,
    val lifts: List<Lift> = emptyList(),
    val startedAt: Long? = null,
    val finishedAt: Long? = null,
    val restUntil: Long? = null,
    val restSetId: String? = null,
)

data class TrainingData(
    val exercises: List<Exercise> = emptyList(),
    val current: Workout? = null,
    val templates: List<Workout> = emptyList(),
    val history: List<Workout> = emptyList(),
)

interface WorkoutStore {
    val data: Flow<TrainingData>
    suspend fun seed()
    suspend fun saveExercise(exercise: Exercise)
    suspend fun saveCurrent(workout: Workout)
    suspend fun discardCurrent()
    suspend fun saveTemplate(workout: Workout)
    suspend fun deleteTemplate(id: String)
    suspend fun finish(workout: Workout)

    // A null replacement discards the session. A finished replacement archives it.
    suspend fun replaceCurrent(expected: Workout?, replacement: Workout?): Boolean
}

fun weightText(kg: Double): String = BigDecimal.valueOf(kg).stripTrailingZeros()
    .toPlainString().replace('.', ',')

fun durationText(seconds: Long): String {
    val time = seconds.coerceAtLeast(0)
    val minutesAndSeconds = String.format(Locale.ROOT, "%02d:%02d", time / 60 % 60, time % 60)
    return if (time < 3600) minutesAndSeconds else "${time / 3600}:$minutesAndSeconds"
}
