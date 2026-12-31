package com.example.pulsetrack

import com.example.pulsetrack.workout.Lift
import com.example.pulsetrack.workout.LiftSet
import com.example.pulsetrack.workout.TrainingData
import com.example.pulsetrack.workout.Workout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZonedDateTime

class WidgetSummaryTest {
    @Test fun localWeekBoundaryAndPrivateTitle() {
        val now = ZonedDateTime.parse("2026-03-23T00:01+05:00[Asia/Yekaterinburg]")
        val monday = now.minusMinutes(1).toInstant().toEpochMilli()
        val active =
            Workout(
                name = "Личный план",
                startedAt = monday,
                lifts = listOf(Lift(exerciseId = "squat", sets = listOf(LiftSet(done = true), LiftSet()))),
            )
        val data =
            TrainingData(
                current = active,
                history =
                    listOf(active.copy(startedAt = monday - 1, finishedAt = monday), active.copy(finishedAt = monday)),
            )
        val summary = data.widgetSummary(ReminderPlan(), now)
        assertTrue(summary.active)
        assertEquals(1, summary.count)
        assertEquals("Подходы · 1 из 2", summary.detail)
        assertFalse(summary.toString().contains(active.name))
    }

    @Test fun noInventedSchedule() {
        val now = ZonedDateTime.parse("2026-03-23T12:00Z")
        val plan = ReminderPlan(setOf(now.dayOfWeek))
        assertTrue(TrainingData().widgetSummary(plan, now).title.contains("18:00"))
        assertEquals("Нет расписания", TrainingData().widgetSummary(ReminderPlan(), now).title)
    }
}
