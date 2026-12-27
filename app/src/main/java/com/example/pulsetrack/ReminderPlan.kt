package com.example.pulsetrack

import android.content.Context
import androidx.core.content.edit
import java.time.DayOfWeek
import java.time.LocalTime

internal const val OPEN_WORKOUTS = "com.example.pulsetrack.OPEN_WORKOUTS"

internal data class ReminderPlan(
    val days: Set<DayOfWeek> = emptySet(),
    val time: LocalTime = LocalTime.of(18, 0),
    val rest: Boolean = false,
)

private val Context.reminders get() = getSharedPreferences("reminders", Context.MODE_PRIVATE)

internal fun Context.reminderPlan(): ReminderPlan {
    val prefs = reminders
    val enabled = prefs.getStringSet("days", emptySet()).orEmpty()
    val minute = prefs.getInt("minute", 18 * 60).coerceIn(0, 1439)
    return ReminderPlan(
        DayOfWeek.entries.filterTo(mutableSetOf()) { it.name in enabled },
        LocalTime.of(minute / 60, minute % 60),
        prefs.getBoolean("rest", false),
    )
}

internal fun Context.saveReminderPlan(plan: ReminderPlan) {
    reminders.edit {
        putStringSet("days", plan.days.mapTo(mutableSetOf()) { it.name })
        putInt("minute", plan.time.toSecondOfDay() / 60)
        putBoolean("rest", plan.rest)
    }
    AlertScheduler.refresh(applicationContext)
    refreshWidget(applicationContext)
}
