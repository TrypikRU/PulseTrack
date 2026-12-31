package com.example.pulsetrack.workout.ui

import com.example.pulsetrack.workout.Lift
import com.example.pulsetrack.workout.LiftSet
import com.example.pulsetrack.workout.Workout
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.last
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.yield
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test
import java.time.LocalDate
import java.time.Month
import java.time.ZoneOffset
import kotlin.time.Duration.Companion.milliseconds

@OptIn(ExperimentalCoroutinesApi::class)
class AnalyticsTest {
    private val first = LocalDate.of(2024, 3, 1)
    private val zone = ZoneOffset.ofHours(3)

    private fun request(
        exercise: String = "",
        history: List<Workout> = emptyList(),
    ) = AnalyticsRequest(history, zone, exercise, PeriodUnit.Month, first)

    @Test fun changingFilterCancelsBothPeriodsAndOnlyPublishesLatest() =
        runTest {
            val old = request()
            val latest = request("row")
            val requests = MutableStateFlow<AnalyticsRequest?>(old)
            val results = mutableListOf<AnalyticsState>()
            val cancelled = mutableSetOf<LocalDate>()
            requests
                .analytics(StandardTestDispatcher(testScheduler)) { query, date ->
                    if (query === old) {
                        try {
                            awaitCancellation()
                        } finally {
                            cancelled += date
                        }
                    }
                    AnalyticsPeriod(listOf(Totals(sessions = 2)))
                }.onEach { results += it }
                .launchIn(backgroundScope)
            runCurrent()
            requests.value = latest
            runCurrent()
            assertEquals(setOf(old.prior, old.first), cancelled)
            val ready = results.filterIsInstance<AnalyticsState.Ready>().single()
            assertSame(latest, ready.request)
            assertFalse(results.any { it is AnalyticsState.Failed })
        }

    @Test fun previousFailureDoesNotCancelCurrent() =
        runTest {
            val result =
                flowOf(request())
                    .analytics(StandardTestDispatcher(testScheduler)) { query, date ->
                        if (date == query.prior) error("comparison unavailable")
                        yield()
                        AnalyticsPeriod(listOf(Totals(sessions = 1)))
                    }.last() as AnalyticsState.Ready
            assertEquals(1, result.current.total.sessions)
            assertNull(result.previous)
        }

    @Test fun currentFailureAllowsRetryWithSameFilters() =
        runTest {
            val failed = request()
            val retry = request()
            val results =
                flow {
                    emit(failed)
                    delay(10.milliseconds)
                    emit(retry)
                }.analytics(StandardTestDispatcher(testScheduler)) { query, date ->
                    if (query === failed && date == first) error("calculation unavailable")
                    AnalyticsPeriod(listOf(Totals()))
                }.toList()
            assertSame(failed, results.filterIsInstance<AnalyticsState.Failed>().single().request)
            assertSame(retry, (results.last() as AnalyticsState.Ready).request)
        }

    @Test fun adjacentPeriodsPartitionHistoryAtLocalMidnight() =
        runTest {
            val boundary = first.atStartOfDay(zone).toInstant().toEpochMilli()
            val lift = Lift(exerciseId = "row", sets = listOf(LiftSet(reps = 3, kg = 10.0, done = true)))
            val workout =
                Workout(
                    name = "A",
                    lifts = listOf(lift, lift.copy(exerciseId = "squat")),
                    startedAt = boundary,
                    finishedAt = boundary + 5000,
                )
            val query = request("row", listOf(workout.copy(startedAt = boundary - 1), workout))
            val result = flowOf(query).analytics(StandardTestDispatcher(testScheduler)).last() as AnalyticsState.Ready
            assertEquals(
                30.0,
                result.current.series
                    .getValue(Metric.Volume)
                    .first(),
                0.001,
            )
            assertEquals(
                31,
                result.current.series
                    .getValue(Metric.Volume)
                    .size,
            )
            val previous = requireNotNull(result.previous)
            assertEquals(29, previous.series.getValue(Metric.Reps).size)
            assertEquals(3.0, previous.series.getValue(Metric.Reps).last(), 0.001)
            assertEquals(1, previous.total.sessions)
            assertEquals(1, result.current.total.sessions)
        }
}
