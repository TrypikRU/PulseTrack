package com.example.pulsetrack

import com.example.pulsetrack.workout.Lift
import com.example.pulsetrack.workout.LiftSet
import com.example.pulsetrack.workout.Workout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.DayOfWeek
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime

class AlertSchedulerTest {
    private val now = ZonedDateTime.parse("2026-03-23T18:00+01:00[Europe/Berlin]")
    private val monday = ReminderPlan(setOf(DayOfWeek.MONDAY), LocalTime.of(18, 0))

    @Test fun schedulesOnlyFutureSelectedDays() {
        assertNull(ReminderPlan().nextReminder(now))
        assertEquals(now, monday.nextReminder(now.minusMinutes(1)))
        assertEquals(now.plusWeeks(1), monday.nextReminder(now))
        assertEquals(now.plusDays(2), monday.copy(days = monday.days + DayOfWeek.WEDNESDAY).nextReminder(now))
    }

    @Test fun usesLocalTimeAcrossClockChanges() {
        val sunday = ReminderPlan(setOf(DayOfWeek.SUNDAY), LocalTime.of(2, 30))
        assertEquals(ZonedDateTime.parse("2026-03-29T03:30+02:00[Europe/Berlin]"), sunday.nextReminder(now))
        val first = ZonedDateTime.parse("2026-10-25T02:30+02:00[Europe/Berlin]")
        assertEquals(first.plusWeeks(1), sunday.nextReminder(first))
    }

    @Test fun rejectsCancelledChangedAndExpiredReminders() {
        val due = now.toInstant().toEpochMilli()
        assertTrue(monday.isReminderDue(due, now.plusMinutes(5)))
        assertFalse(monday.isReminderDue(due, now.minusSeconds(1)))
        assertFalse(monday.isReminderDue(due, now.plusHours(2)))
        assertFalse(monday.isReminderDue(due, now.withZoneSameInstant(ZoneId.of("UTC"))))
        assertFalse(monday.copy(days = emptySet()).isReminderDue(due, now))
        assertFalse(monday.copy(time = LocalTime.NOON).isReminderDue(due, now))
    }

    @Test fun requiresRunningWorkoutAndCompletedSet() {
        val workout =
            Workout(
                name = "A",
                startedAt = 1,
                restUntil = 90_000,
                restSetId = "set",
                lifts = listOf(Lift(exerciseId = "ex", sets = listOf(LiftSet(id = "set", done = true)))),
            )
        assertEquals(90_000L, workout.alertDeadline())
        assertNull(workout.copy(restSetId = null).alertDeadline())
        assertNull(workout.copy(startedAt = null).alertDeadline())
        assertNull(workout.copy(finishedAt = 80_000).alertDeadline())
        assertNull(workout.copy(lifts = emptyList()).alertDeadline())
        assertTrue(isRestDue(90_000, workout.alertDeadline(), 90_000))
        assertFalse(isRestDue(90_000, null, 90_000))
        assertFalse(isRestDue(90_000, 95_000, 90_000))
        assertFalse(isRestDue(90_000, 90_000, 89_999))
        assertFalse(isRestDue(90_000, 90_000, 210_001))
    }
}
