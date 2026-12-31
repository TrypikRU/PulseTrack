package com.example.pulsetrack

import android.content.Context
import androidx.core.content.edit
import java.time.DayOfWeek
import java.time.LocalTime

private const val DEFAULT_HOUR = 18
private const val MINUTES_PER_HOUR = 60
private const val SECONDS_PER_MINUTE = 60
private const val LAST_MINUTE_OF_DAY = 1439

internal const val OPEN_WORKOUTS = "com.example.pulsetrack.OPEN_WORKOUTS"

internal data class ReminderPlan(
    val days: Set<DayOfWeek> = emptySet(),
    val time: LocalTime = LocalTime.of(DEFAULT_HOUR, 0),
    val rest: Boolean = false,
)

private val Context.reminders get() = getSharedPreferences("reminders", Context.MODE_PRIVATE)

internal fun Context.reminderPlan(): ReminderPlan {
    val prefs = reminders
    val enabled = prefs.getStringSet("days", emptySet()).orEmpty()
    val minute = prefs.getInt("minute", DEFAULT_HOUR * MINUTES_PER_HOUR).coerceIn(0, LAST_MINUTE_OF_DAY)
    return ReminderPlan(
        DayOfWeek.entries.filterTo(mutableSetOf()) { it.name in enabled },
        LocalTime.of(minute / MINUTES_PER_HOUR, minute % MINUTES_PER_HOUR),
        prefs.getBoolean("rest", false),
    )
}

internal fun Context.saveReminderPlan(plan: ReminderPlan) {
    reminders.edit {
        putStringSet("days", plan.days.mapTo(mutableSetOf()) { it.name })
        putInt("minute", plan.time.toSecondOfDay() / SECONDS_PER_MINUTE)
        putBoolean("rest", plan.rest)
    }
    AlertScheduler.refresh(applicationContext)
    refreshWidget(applicationContext)
}
