package com.example.pulsetrack.workout

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Test

class WorkoutRulesTest {
    private val session =
        Workout(
            name = "Сила",
            startedAt = 1000,
            lifts =
                listOf(
                    Lift(
                        exerciseId = "bench",
                        restSeconds = 60,
                        sets = listOf(LiftSet("a", 8, 22.5), LiftSet("b", 6, 25.0)),
                    ),
                ),
        )

    @Test fun restFollowsLastCompletedSet() {
        val both = session.toggleSet("a", 2000).toggleSet("b", 3000)
        assertEquals(63000L, both.restUntil)
        assertEquals(330.0, both.volumeKg, 0.001)
        val one = both.toggleSet("a", 5000)
        assertEquals("b", one.restSetId)
        assertNull(one.toggleSet("b", 6000).restUntil)
        assertNull(one.copy(lifts = emptyList()).withValidRest().restUntil)
    }

    @Test fun completionKeepsPlanButCountsOnlyActualWork() {
        val result = session.toggleSet("a", 2000).finishAt(4000)
        assertEquals(1, result.completedSets)
        assertEquals(2, result.totalSets)
        assertEquals(180.0, result.volumeKg, 0.001)
        assertNull(result.restUntil)
        assertEquals(result, result.toggleSet("a", 5000))
    }

    @Test fun templatesHaveIndependentKeysAndNoSessionState() {
        val plan = session.toggleSet("a", 2000).asPlan()
        assertNotEquals(session.id, plan.id)
        assertNotEquals(session.lifts.first().id, plan.lifts.first().id)
        assertNotEquals(
            "a",
            plan.lifts
                .first()
                .sets
                .first()
                .id,
        )
        assertEquals(
            22.5,
            plan.lifts
                .first()
                .sets
                .first()
                .kg,
            0.001,
        )
        assertNull(plan.startedAt)
        assertNull(plan.restUntil)
        assertEquals(0, plan.completedSets)
        assertEquals(
            plan,
            plan.toggleSet(
                plan.lifts
                    .first()
                    .sets
                    .first()
                    .id,
                1000,
            ),
        )
    }

    @Test(expected = IllegalArgumentException::class)
    fun noEmptyHistory() {
        session.finishAt(3000)
    }

    @Test fun fractionalLoadsAreExactInSummary() {
        val lift = Lift(exerciseId = "bench", sets = listOf(LiftSet(reps = 3, kg = 0.1, done = true)))
        assertEquals("0,3", weightText(session.copy(lifts = listOf(lift)).volumeKg))
    }

    @Test fun formatDurationsAndLoads() {
        assertEquals("00:00", durationText(-1))
        assertEquals("1:01:01", durationText(3661))
        assertEquals("12,75", weightText(12.75))
    }
}
