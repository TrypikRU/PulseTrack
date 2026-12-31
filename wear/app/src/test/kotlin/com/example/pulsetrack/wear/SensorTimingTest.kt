package com.example.pulsetrack.wear

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class SensorTimingTest {
    @Test
    fun rejectsOldSamplesAndInvalidReadingsWithoutClamping() {
        assertNull(measuredBpm(100, 99, 72.0))
        for (invalid in listOf(Double.NaN, Double.POSITIVE_INFINITY, -1.0, 0.0, 301.0)) {
            assertNull(measuredBpm(100, 101, invalid))
        }
        assertEquals(73, measuredBpm(100, 100, 72.6))
    }

    @Test
    fun restoredRestUsesRemainingTimeAndIgnoresReplay() =
        runTest {
            val now = { 45_000L + testScheduler.currentTime }
            assertTrue(waitForRest(60_000, now) { true })
            assertEquals(15_000L, testScheduler.currentTime)
            assertFalse(waitForRest(60_000, now) { true })
        }

    @Test
    fun skippedOrReplacedRestDoesNotAlert() =
        runTest {
            val now = { testScheduler.currentTime }
            var alerted = false
            val rest = launch { alerted = waitForRest(30_000, now) { true } }
            runCurrent()
            rest.cancelAndJoin()
            assertFalse(alerted)
            assertFalse(waitForRest(60_000, now) { false })
        }
}
