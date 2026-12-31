package com.example.pulsetrack.health

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class IndicatorsTest {
    private val session = Reading("session", Metric.SESSION, SAMSUNG, null, 0, 1_240_000, 0)
    private val training =
        session.copy(
            id = "watch",
            metric = Metric.HEART,
            samples = List(124) { Pulse(it * 10_000L, 110 + it % 20) },
        )
    private val background =
        training.copy(
            id = "background",
            start = -60_000,
            end = 86_400_000,
            samples = listOf(Pulse(120_000, 72), Pulse(525_000, 75)),
        )

    @Test fun workoutAndDayKeep124TrainingSamplesWithoutTwoOverlappingReadings() {
        val rows = listOf(background, session, training, training)
        val workout = rows.indicators(session.start, session.end, session)
        assertEquals(training.samples, workout.pulse)
        assertEquals(0, workout.backgroundPulseCount)
        assertEquals(workout, rows.indicators(0, 86_400_000))
    }

    @Test fun nearMatchFillsOnlyRealGapAndHandlesMidnight() {
        val partial =
            training.copy(
                start = -20_000,
                end = session.end + 30_000,
                samples = training.samples.filterNot { it.time in 450_000L..600_000L },
            )
        val rows = listOf(session, partial, background.copy(samples = listOf(Pulse(121_000, 72), Pulse(525_000, 75))))
        val workout = rows.indicators(0, session.end, session)
        assertEquals(1, workout.backgroundPulseCount)
        assertEquals((partial.samples + Pulse(525_000, 75)).sortedBy { it.time }, workout.pulse)
        val before = rows.indicators(0, 121_000)
        val after = rows.indicators(121_000, 86_400_000)
        assertEquals(workout.pulse, before.pulse + after.pulse)
    }

    @Test fun backgroundWithoutTrainingSurvivesButAnotherOriginCannotSupplyWorkoutData() {
        val rows = listOf(background, training.copy(origin = DEMO))
        val actual = rows.indicators(0, session.end, session)
        assertEquals(background.samples, actual.pulse)
        assertEquals(2, actual.backgroundPulseCount)
        assertEquals(actual, listOf(background).indicators(0, session.end))
        assertEquals(Indicators(), listOf(session).indicators(0, session.end, session))
    }

    @Test fun denseSeriesPreservesEveryDistinctTimestampAndExcludesEnd() {
        val samples = List(12_401) { Pulse(it * 100L, 100 + it % 60) }
        val actual = listOf(training.copy(samples = samples), background).indicators(0, session.end, session)
        assertEquals(samples.dropLast(1), actual.pulse)
    }

    @Test fun roundedZeroFromDailyStepsIsAnEstimate() {
        val daily = session.copy(metric = Metric.STEPS, end = 86_400_000, value = 10.0)
        val estimate = listOf(daily).indicators(0, session.end, session)
        assertEquals(0L, estimate.steps)
        assertTrue(estimate.stepsEstimated)
        assertFalse(estimate.energyEstimated)
        val measured = listOf(daily.copy(value = 0.0)).indicators(0, daily.end)
        assertEquals(0L, measured.steps)
        assertFalse(measured.stepsEstimated)
    }

    @Test fun partialOverlapsFlagOnlyProratedMetrics() {
        val first = session.copy(metric = Metric.STEPS, end = 100_000, value = 100.0)
        val second = first.copy(id = "later", start = 50_000, end = 150_000)
        val energy = first.copy(metric = Metric.TOTAL, value = 50.0)
        val actual = listOf(second, first, energy).indicators(0, session.end)
        assertEquals(150L, actual.steps)
        assertTrue(actual.stepsEstimated)
        assertFalse(actual.energyEstimated)
        val clipped = listOf(first, energy).indicators(50_000, session.end)
        assertEquals(25.0, clipped.totalKcal)
        assertTrue(clipped.energyEstimated)
    }
}
