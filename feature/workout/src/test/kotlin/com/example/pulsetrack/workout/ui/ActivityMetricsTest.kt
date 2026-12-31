package com.example.pulsetrack.workout.ui

import com.example.pulsetrack.workout.Lift
import com.example.pulsetrack.workout.LiftSet
import com.example.pulsetrack.workout.Workout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.LocalDate
import java.time.Month
import java.time.ZoneOffset

class ActivityMetricsTest {
    @Test fun weeksStartOnMondayAndQuartersCrossYearBoundary() {
        val date = LocalDate.of(2024, 12, 31)
        assertEquals(LocalDate.of(2024, 12, 30), PeriodUnit.Week.first(date))
        val first = PeriodUnit.Quarter.first(date)
        assertEquals(LocalDate.of(2024, 10, 1), first)
        assertEquals(LocalDate.of(2025, 1, 1), PeriodUnit.Quarter.move(first, 1))
        val leap = PeriodUnit.Year.first(date)
        assertEquals(366, emptyMap<LocalDate, Totals>().series(leap, leap.plusYears(1)).size)
    }

    @Test fun adjacentMonthsUseTheirOwnLengthAndIncludeEachDayOnce() {
        val march = PeriodUnit.Month.first(LocalDate.of(2024, 3, 31))
        val february = PeriodUnit.Month.move(march, -1)
        val april = PeriodUnit.Month.move(march, 1)
        val days =
            mapOf(
                march.minusDays(1) to Totals(sessions = 1, load = 1250),
                march to Totals(sessions = 2, load = 3000),
                april.minusDays(1) to Totals(sessions = 1, load = 2500),
                april to Totals(sessions = 1, load = 8000),
            )
        assertEquals(29, days.series(february, march).size)
        assertEquals(12.5, days.series(february, march).total().kg, 0.001)
        assertEquals(31, days.series(march, april).size)
        assertEquals(55.0, days.series(march, april).total().kg, 0.001)
        assertEquals(3, days.series(march, april).total().sessions)
    }

    @Test fun dayUsesLocalStartAndCountsOnlyCompletedSets() {
        val start = Instant.parse("2024-12-31T23:59:30Z").toEpochMilli()
        val lift = Lift(exerciseId = "row", sets = listOf(LiftSet(reps = 3, kg = 22.5, done = true), LiftSet()))
        val session =
            Workout(
                name = "A",
                lifts = listOf(lift, lift.copy(exerciseId = "squat")),
                startedAt = start,
                finishedAt = start + 75_000,
            )
        val day = LocalDate.of(2025, 1, 1)
        val zone = ZoneOffset.ofHours(3)
        val all = dailyTotals(listOf(session, session.copy(finishedAt = null)), zone)
        assertEquals(Totals(1, 75, 2, 6, 13500, 22.5), all[day])
        val filtered = dailyTotals(listOf(session, session), zone, "row")
        assertEquals(Totals(2, 150, 2, 6, 13500, 22.5), filtered[day])
        assertTrue(dailyTotals(listOf(session), zone, "bench").isEmpty())
    }
}
