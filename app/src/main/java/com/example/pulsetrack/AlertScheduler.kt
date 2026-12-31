package com.example.pulsetrack

import android.Manifest
import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import androidx.core.content.edit
import com.example.pulsetrack.workout.Workout
import com.example.pulsetrack.workout.withValidRest
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.ZonedDateTime
import kotlin.time.Duration.Companion.milliseconds

private const val DAYS_PER_WEEK = 7L
private const val REMINDER_WINDOW_MS = 3_600_000L
private const val REST_WINDOW_MS = 120_000L

private const val ALERT_DUE = "com.example.pulsetrack.ALERT_DUE"

internal fun ReminderPlan.nextReminder(now: ZonedDateTime): ZonedDateTime? =
    (0L..DAYS_PER_WEEK)
        .asSequence()
        .map { now.toLocalDate().plusDays(it) }
        .filter { it.dayOfWeek in days }
        .map { it.atTime(time).atZone(now.zone) }
        .firstOrNull { it.isAfter(now) }

internal fun Workout?.alertDeadline(): Long? =
    this?.takeIf { it.startedAt != null && it.finishedAt == null }?.withValidRest()?.restUntil

internal fun ReminderPlan.isReminderDue(
    due: Long,
    now: ZonedDateTime,
): Boolean {
    if (due <= 0L || now.toInstant().toEpochMilli() - due !in 0L..REMINDER_WINDOW_MS) return false
    val date = Instant.ofEpochMilli(due).atZone(now.zone).toLocalDate()
    return date.dayOfWeek in days &&
        date
            .atTime(time)
            .atZone(now.zone)
            .toInstant()
            .toEpochMilli() == due
}

internal fun isRestDue(
    due: Long,
    current: Long?,
    now: Long,
) = due > 0L && due == current && now - due in 0L..REST_WINDOW_MS

private enum class Alert(
    val id: Int,
    val title: String,
    val text: String,
    val importance: Int,
) {
    Training(801, "Напоминания о тренировках", "Время тренировки", NotificationManager.IMPORTANCE_DEFAULT),
    Rest(802, "Таймер отдыха", "Отдых завершён", NotificationManager.IMPORTANCE_HIGH),
}

internal val Context.alertManager: NotificationManager get() =
    requireNotNull(
        getSystemService(NotificationManager::class.java),
    )

internal object AlertScheduler {
    // All alarm changes and delivery decisions run on the main dispatcher.
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val timers = mutableMapOf<Alert, Job>()

    fun start(app: PulseTrackApplication) {
        val manager = app.alertManager
        manager.createNotificationChannels(Alert.entries.map { NotificationChannel(it.name, it.title, it.importance) })
        scheduleTraining(app)
        scope.launch {
            app.workouts.currentSession.map { it.alertDeadline() }.distinctUntilChanged().collect {
                scheduleRest(app, it)
            }
        }
    }

    fun refresh(context: Context) {
        scope.launch { refreshAll(context.applicationContext as PulseTrackApplication) }
    }

    internal suspend fun refreshAll(app: PulseTrackApplication) {
        scheduleTraining(app)
        scheduleRest(
            app,
            app.workouts.currentSession
                .first()
                .alertDeadline(),
        )
    }

    private fun scheduleTraining(app: PulseTrackApplication) {
        val plan = app.reminderPlan()
        val now = ZonedDateTime.now()
        val due = app.pending(Alert.Training)
        if (plan.isReminderDue(due, now)) notify(app, Alert.Training)
        schedule(app, Alert.Training, plan.nextReminder(now)?.toInstant()?.toEpochMilli())
    }

    private fun scheduleRest(
        app: PulseTrackApplication,
        deadline: Long?,
    ) {
        val current = deadline.takeIf { app.reminderPlan().rest }
        val now = System.currentTimeMillis()
        if (isRestDue(app.pending(Alert.Rest), current, now)) notify(app, Alert.Rest)
        if (current == null || current > now) app.alertManager.cancel(Alert.Rest.id)
        schedule(app, Alert.Rest, current?.takeIf { it > now })
    }

    // Only the two armed timestamps survive process death. Consuming a timestamp
    // disarms both the in-process timer and the system alarm for that occurrence.
    private fun Context.pending(alert: Alert) =
        getSharedPreferences("alerts", Context.MODE_PRIVATE).getLong(alert.name, 0L)

    private fun schedule(
        app: PulseTrackApplication,
        alert: Alert,
        requested: Long?,
    ) {
        val due = requested?.takeIf { app.alertManager.areNotificationsEnabled() }
        val alarms = requireNotNull(app.getSystemService(AlarmManager::class.java))
        val operation =
            PendingIntent.getBroadcast(
                app,
                alert.id,
                Intent(app, AlertReceiver::class.java).setAction(ALERT_DUE),
                PendingIntent.FLAG_IMMUTABLE,
            )
        timers.remove(alert)?.cancel()
        app.getSharedPreferences("alerts", Context.MODE_PRIVATE).edit { putLong(alert.name, due ?: 0L) }
        if (due == null) {
            alarms.cancel(operation)
            if (alert == Alert.Training) app.alertManager.cancel(alert.id)
            return
        }
        alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, due, operation)
        timers[alert] =
            scope.launch {
                delay((due - System.currentTimeMillis()).coerceAtLeast(1L).milliseconds)
                when (alert) {
                    Alert.Training -> {
                        scheduleTraining(app)
                        refreshWidget(app)
                    }
                    Alert.Rest ->
                        scheduleRest(
                            app,
                            app.workouts.currentSession
                                .first()
                                .alertDeadline(),
                        )
                }
            }
    }

    private fun notify(
        app: PulseTrackApplication,
        alert: Alert,
    ) {
        val manager = app.alertManager
        if (app.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED ||
            !manager.areNotificationsEnabled()
        ) {
            return
        }
        val open =
            Intent(app, MainActivity::class.java)
                .setAction(OPEN_WORKOUTS)
                .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        val notification =
            Notification
                .Builder(app, alert.name)
                .setSmallIcon(R.drawable.ic_alert)
                .setContentTitle(alert.text)
                .setContentIntent(PendingIntent.getActivity(app, alert.id, open, PendingIntent.FLAG_IMMUTABLE))
                .setVisibility(Notification.VISIBILITY_PRIVATE)
                .setLocalOnly(alert == Alert.Rest)
                .setAutoCancel(true)
                .setTimeoutAfter(if (alert == Alert.Rest) REST_WINDOW_MS else REMINDER_WINDOW_MS)
                .build()
        manager.notify(alert.id, notification)
    }
}

class AlertReceiver : BroadcastReceiver() {
    override fun onReceive(
        context: Context,
        intent: Intent,
    ) {
        when (intent.action) {
            ALERT_DUE, Intent.ACTION_BOOT_COMPLETED, Intent.ACTION_MY_PACKAGE_REPLACED,
            Intent.ACTION_TIME_CHANGED, Intent.ACTION_TIMEZONE_CHANGED,
            -> Unit
            else -> return
        }
        val result = goAsync()
        CoroutineScope(Dispatchers.Main.immediate).launch {
            try {
                AlertScheduler.refreshAll(context.applicationContext as PulseTrackApplication)
                refreshWidget(context.applicationContext)
            } finally {
                result.finish()
            }
        }
    }
}
