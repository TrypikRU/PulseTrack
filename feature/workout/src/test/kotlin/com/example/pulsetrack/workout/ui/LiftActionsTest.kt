package com.example.pulsetrack.workout.ui

import com.example.pulsetrack.workout.Lift
import com.example.pulsetrack.workout.Workout
import org.junit.Assert.assertEquals
import org.junit.Test

class LiftActionsTest {
    @Test fun actionsFollowTheSelectedLiftEvenWhenExercisesRepeat() {
        val first = Lift(exerciseId = "bench")
        val second = Lift(exerciseId = "bench")
        var workout = Workout(name = "Plan", lifts = listOf(first, second))
        val actions = EditorActions({ workout = it(workout) }, {}, {})
        val selected = LiftActions(second.id, actions)

        selected.onMove(1)
        assertEquals(listOf(first, second), workout.lifts)
        selected.onMove(-1)
        selected.onEdit { it.copy(restSeconds = 15) }
        assertEquals(listOf(second.copy(restSeconds = 15), first), workout.lifts)

        selected.onRemove()
        selected.onMove(1)
        selected.onEdit { it.copy(restSeconds = 0) }
        assertEquals(listOf(first), workout.lifts)
    }
}
