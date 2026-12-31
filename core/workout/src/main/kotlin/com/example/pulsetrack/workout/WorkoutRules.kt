package com.example.pulsetrack.workout

import kotlin.math.roundToLong

val Workout.completedSets get() = lifts.sumOf { lift -> lift.sets.count { it.done } }
val Workout.totalSets get() = lifts.sumOf { it.sets.size }

// Use whole hundredths to avoid binary rounding artifacts across sets and sessions.
val Workout.volumeHundredths get() =
    lifts.sumOf { lift ->
        lift.sets.sumOf {
            if (it.done) (it.kg * 100).roundToLong() * it.reps else 0L
        }
    }
val Workout.volumeKg get() = volumeHundredths / 100.0

fun Workout.asPlan(title: String = name) =
    Workout(
        name = title.trim(),
        lifts =
            lifts.map { lift ->
                Lift(
                    exerciseId = lift.exerciseId,
                    restSeconds = lift.restSeconds,
                    sets = lift.sets.map { LiftSet(kg = it.kg, reps = it.reps) },
                )
            },
    )

fun Workout.toggleSet(
    id: String,
    now: Long,
): Workout {
    val owner =
        if (startedAt != null &&
            finishedAt == null
        ) {
            lifts.find { it.sets.any { set -> set.id == id } }
        } else {
            null
        }
    if (owner == null) return this
    val target = owner.sets.first { it.id == id }
    val startRest = !target.done && owner.restSeconds > 0
    val keepRest = target.done && restSetId != id
    return copy(
        lifts =
            lifts.map { lift ->
                if (lift.id != owner.id) {
                    lift
                } else {
                    lift.copy(
                        sets =
                            lift.sets.map {
                                if (it.id == id) it.copy(done = !it.done) else it
                            },
                    )
                }
            },
        restUntil =
            when {
                keepRest -> restUntil
                startRest -> now + owner.restSeconds * 1000L
                else -> null
            },
        restSetId = if (keepRest) restSetId else id.takeIf { startRest },
    )
}

fun Workout.withValidRest(): Workout =
    if (lifts.any { lift -> lift.sets.any { it.id == restSetId && it.done } }) {
        this
    } else {
        copy(restUntil = null, restSetId = null)
    }

fun Workout.finishAt(now: Long): Workout {
    require(startedAt != null && finishedAt == null && completedSets > 0)
    return copy(
        name = name.trim(),
        finishedAt = now.coerceAtLeast(startedAt),
        restSetId = null,
        restUntil = null,
    )
}
