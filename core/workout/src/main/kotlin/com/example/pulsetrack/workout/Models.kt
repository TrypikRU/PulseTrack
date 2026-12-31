package com.example.pulsetrack.workout

import kotlinx.coroutines.flow.Flow
import kotlinx.serialization.Serializable
import java.math.BigDecimal
import java.util.Locale
import java.util.UUID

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
    suspend fun replaceCurrent(
        expected: Workout?,
        replacement: Workout?,
    ): Boolean
}

fun weightText(kg: Double): String =
    BigDecimal
        .valueOf(kg)
        .stripTrailingZeros()
        .toPlainString()
        .replace('.', ',')

private const val SECONDS_PER_MINUTE = 60
private const val MINUTES_PER_HOUR = 60
private const val SECONDS_PER_HOUR = MINUTES_PER_HOUR * SECONDS_PER_MINUTE

fun durationText(seconds: Long): String {
    val time = seconds.coerceAtLeast(0)
    val minutes = time / SECONDS_PER_MINUTE % MINUTES_PER_HOUR
    val minutesAndSeconds = String.format(Locale.ROOT, "%02d:%02d", minutes, time % SECONDS_PER_MINUTE)
    return if (time < SECONDS_PER_HOUR) minutesAndSeconds else "${time / SECONDS_PER_HOUR}:$minutesAndSeconds"
}
