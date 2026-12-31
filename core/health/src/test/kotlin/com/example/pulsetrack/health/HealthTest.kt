package com.example.pulsetrack.health

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset

class HealthTest {
    private val session =
        Reading("session", Metric.SESSION, SAMSUNG, null, 0, 3600000, 10800, activity = ActivityKind.STRENGTH)
    private val local = LocalSession("w", "Силовая", 30000, 3600000)
    private val access = Access(Availability.READY, Metric.entries.toSet())

    @Test fun suggestionsRespectBothEdgesTypeAndSource() {
        assertEquals(Confidence.HIGH, compareSession(session, local).confidence)
        assertFalse(compareSession(session.copy(activity = ActivityKind.OTHER), local).suggested)
        assertFalse(compareSession(session.copy(activity = ActivityKind.UNKNOWN), local).suggested)
        assertFalse(session.copy(origin = DEMO).canLink(false))
        assertFalse(compareSession(session.copy(start = -360000), local).suggested)
        assertFalse(compareSession(session.copy(end = 4000000), local).suggested)
        assertFalse(compareSession(session, local.copy(start = 3600000, end = 7200000)).suggested)
    }

    @Test fun genericShortSessionGivesWeakSuggestionForLateStart() {
        val general = session.copy(activity = ActivityKind.GENERAL, end = 128000)
        val late = local.copy(start = 88000, end = 138000)
        val result = compareSession(general, late)
        assertTrue(result.suggested)
        assertEquals(Confidence.LOW, result.confidence)
        assertEquals(31, result.overlapPercent)
        assertEquals(61, result.durationDifferencePercent)
        assertEquals(88000L, result.startDeltaMs)
        assertEquals(10000L, result.endDeltaMs)
        assertEquals(Confidence.MEDIUM, compareSession(general, late.copy(start = 0)).confidence)
        assertFalse(compareSession(general, late.copy(start = 98000)).suggested)
    }

    @Test fun closestCandidateRanksFirstAndManualOptionsIncludeOtherDates() {
        val otherDay = local.copy(id = "day", start = 86400000, end = 90000000)
        val same = local.copy(id = "exact", start = 0)
        val result =
            Snapshot(listOf(session), emptyList(), emptyList())
                .summary(false, access, listOf(local, otherDay, same), ZoneOffset.UTC)
        assertEquals(
            listOf(same, local),
            result.sessions
                .single()
                .suggestions
                .map { it.local },
        )
        assertEquals(otherDay, result.available.first())
        assertNull(result.sessions.single().linked)
    }

    @Test fun linkIsExplicitAndEachLocalRecordCanOnlyBeUsedOnce() {
        val rows = listOf(session, session.copy(id = "other"))
        val snapshot = Snapshot(rows, emptyList(), emptyList())
        val choices = snapshot.summary(false, access, listOf(local), ZoneOffset.UTC)
        assertTrue(choices.sessions.all { it.linked == null && it.suggestions.single().local == local })
        val linked =
            snapshot
                .copy(links = listOf(Link(false, session.id, local.id, SAMSUNG)))
                .summary(false, access, listOf(local), ZoneOffset.UTC)
        assertEquals(local, linked.sessions.single { it.record.id == session.id }.linked)
        assertTrue(linked.sessions.all { it.suggestions.isEmpty() })
        assertTrue(linked.available.isEmpty())
    }

    @Test fun intervalsKeepEnergySeparateAndOnlyCountOverlapsOnce() {
        val steps = session.copy(metric = Metric.STEPS, end = 7200000, value = 600.0)
        val rows =
            listOf(
                session,
                steps,
                steps.copy(id = "duplicate"),
                steps.copy(metric = Metric.ACTIVE, value = 200.0),
                steps.copy(metric = Metric.TOTAL, value = 340.0),
                steps.copy(
                    metric = Metric.HEART,
                    samples = listOf(Pulse(0, 90), Pulse(3599000, 132), Pulse(3600000, 99)),
                ),
            )
        val snapshot = Snapshot(rows, emptyList(), emptyList())
        val actual =
            snapshot
                .summary(false, access, listOf(local), ZoneOffset.UTC)
                .sessions
                .single()
                .indicators
        assertEquals(300L, actual.steps)
        assertEquals(100.0, actual.activeKcal)
        assertEquals(170.0, actual.totalKcal)
        assertEquals(listOf(90, 132), actual.pulse.map { it.bpm })
        val restricted =
            snapshot.summary(
                false,
                access.copy(granted = setOf(Metric.SESSION)),
                emptyList(),
                ZoneOffset.UTC,
            )
        assertEquals(Indicators(), restricted.sessions.single().indicators)
    }

    @Test fun dayBoundariesRespectDaylightSaving() {
        val start = Instant.parse("2026-03-28T23:00:00Z").toEpochMilli()
        val steps = session.copy(metric = Metric.STEPS, start = start, end = start + 86400000, value = 2400.0)
        val state =
            Snapshot(listOf(steps), emptyList(), emptyList())
                .summary(false, access, emptyList(), ZoneId.of("Europe/Berlin"))
        assertEquals(listOf(100L, 2300L), state.days.map { it.indicators.steps })
    }

    @Test fun fetchKeepsSuccessfulEmptyDistinctFromFailureAndNeverRequestsUngrantedTypes() =
        runTest {
            val source =
                object : HealthSource {
                    override suspend fun access() = access

                    override suspend fun read(
                        metric: Metric,
                        from: Long,
                        until: Long,
                    ): List<Reading> =
                        when (metric) {
                            Metric.SESSION -> listOf(session, session)
                            Metric.STEPS -> emptyList()
                            Metric.HEART -> throw SecurityException()
                            else -> throw AssertionError()
                        }
                }
            assertTrue(fetch(source, emptySet(), 0, 1).isEmpty())
            val result = fetch(source, setOf(Metric.SESSION, Metric.STEPS, Metric.HEART), 0, 1)
            assertEquals(mapOf(Metric.SESSION to listOf(session), Metric.STEPS to emptyList()), result)
        }

    @Test fun cancellationIsNotTreatedAsAnEmptySnapshot() =
        runTest {
            val source =
                object : HealthSource {
                    override suspend fun access() = access

                    override suspend fun read(
                        metric: Metric,
                        from: Long,
                        until: Long,
                    ): List<Reading> = throw CancellationException()
                }
            try {
                fetch(source, setOf(Metric.SESSION), 0L, 1L)
                fail()
            } catch (_: CancellationException) {
                // Expected cancellation on screen teardown.
            }
        }

    @Test fun pulseStorageRoundTripsTimeAndValue() {
        val samples = listOf(Pulse(1800000000000, 78), Pulse(1800000000800, 121))
        val codec = PulseCodec()
        assertEquals(samples, codec.decode(codec.encode(samples)))
    }
}
