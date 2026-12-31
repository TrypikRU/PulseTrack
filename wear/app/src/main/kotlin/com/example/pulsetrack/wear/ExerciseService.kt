package com.example.pulsetrack.wear

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.health.connect.HealthPermissions
import android.os.Build
import android.os.PowerManager
import android.os.VibrationEffect
import android.os.VibratorManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

private const val MAX_REST_LOCK_MS = 600_000L
private const val LOCK_MARGIN_MS = 2_000L
private const val REST_NOTIFICATION_MS = 60_000L
private val restVibration = longArrayOf(0, 180, 120, 180)

class ExerciseService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val controller get() = (application as WearApp).controller
    private val notifications get() = getSystemService(NotificationManager::class.java)!!
    private var observing: Job? = null
    private var measuring: Job? = null
    private var sessionId: String? = null

    override fun onBind(intent: Intent?) = null

    override fun onStartCommand(
        intent: Intent?,
        flags: Int,
        startId: Int,
    ): Int {
        val active =
            controller.state.value.workout?.takeIf {
                it.startedAt != null && it.finishedAt == null
            }
        if (!startTracking() || active == null) {
            stopSelf(startId)
            return START_NOT_STICKY
        }
        if (sessionId != active.id) {
            observing?.cancel()
            measuring?.cancel()
            sessionId = active.id
            observing =
                scope.launch {
                    controller.state
                        .map { state ->
                            state.workout
                                ?.takeIf { it.id == active.id && it.startedAt != null && it.finishedAt == null }
                                ?.let { RestState(it.restUntil) }
                        }.distinctUntilChanged()
                        .collectLatest { current ->
                            if (current == null) {
                                stopSelf()
                                return@collectLatest
                            }
                            notifications.cancel(REST_ID)
                            current.deadline?.let { awaitRest(active.id, it) }
                        }
                }
        }
        if (!hasPermission(heartPermission())) {
            measuring?.cancel()
            controller.sensorStatus("Нет разрешения на измерение пульса")
        } else if (measuring?.isActive != true) {
            measuring = scope.launch { SensorSession(applicationContext, controller, active.id).run() }
        }
        return START_STICKY
    }

    private fun startTracking(): Boolean =
        try {
            notifications.createNotificationChannels(
                listOf(
                    NotificationChannel(TRACKING, "Тренировка", NotificationManager.IMPORTANCE_LOW),
                    NotificationChannel(REST, "Отдых", NotificationManager.IMPORTANCE_DEFAULT),
                ),
            )
            startForeground(
                TRACKING_ID,
                notification(TRACKING, "Идёт тренировка")
                    .setOngoing(true)
                    .setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE)
                    .build(),
            )
            true
        } catch (_: RuntimeException) {
            controller.sensorStatus("Не удалось запустить фоновое отслеживание")
            false
        }

    private data class RestState(
        val deadline: Long?,
    )

    private suspend fun awaitRest(
        id: String,
        deadline: Long,
    ) {
        val remaining = deadline - System.currentTimeMillis()
        if (remaining <= 0) return
        // Hold the CPU only for a bounded rest interval, never for the whole workout.
        val lock =
            getSystemService(PowerManager::class.java)!!
                .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "PulseTrack:rest")
        lock.acquire(remaining.coerceAtMost(MAX_REST_LOCK_MS) + LOCK_MARGIN_MS)
        try {
            val due =
                waitForRest(deadline) {
                    val workout = controller.state.value.workout
                    workout?.id == id && workout.finishedAt == null && workout.restUntil == deadline
                }
            if (!due) return
            getSystemService(VibratorManager::class.java)?.defaultVibrator?.vibrate(
                VibrationEffect.createWaveform(restVibration, -1),
            )
            if (checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED) {
                notifications.notify(
                    REST_ID,
                    notification(
                        REST,
                        "Отдых завершён",
                    ).setAutoCancel(true).setTimeoutAfter(REST_NOTIFICATION_MS).build(),
                )
            }
        } finally {
            if (lock.isHeld) lock.release()
        }
    }

    private fun notification(
        channel: String,
        title: String,
    ): Notification.Builder {
        val open =
            PendingIntent.getActivity(
                this,
                0,
                Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )
        return Notification
            .Builder(this, channel)
            .setContentTitle(title)
            .setContentIntent(open)
            .setSmallIcon(android.R.drawable.ic_media_play)
            .setLocalOnly(true)
    }

    override fun onDestroy() {
        scope.cancel()
        notifications.cancel(REST_ID)
        stopForeground(STOP_FOREGROUND_REMOVE)
        super.onDestroy()
    }

    companion object {
        private const val TRACKING = "workout"
        private const val REST = "rest"
        private const val TRACKING_ID = 101
        private const val REST_ID = 102

        private fun heartPermission() =
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.BAKLAVA) {
                HealthPermissions.READ_HEART_RATE
            } else {
                Manifest.permission.BODY_SENSORS
            }

        fun permissions() =
            arrayOf(
                heartPermission(),
                Manifest.permission.ACTIVITY_RECOGNITION,
                Manifest.permission.POST_NOTIFICATIONS,
            )

        private fun Context.hasPermission(name: String) = checkSelfPermission(name) == PackageManager.PERMISSION_GRANTED

        fun reconcile(
            context: Context,
            workoutId: String?,
        ) {
            val intent = Intent(context, ExerciseService::class.java)
            if (workoutId == null) {
                context.stopService(intent)
                return
            }
            val controller = (context.applicationContext as WearApp).controller
            if (controller.state.value.workout
                    ?.id != workoutId
            ) {
                return
            }
            if (!context.hasPermission(heartPermission()) &&
                !context.hasPermission(Manifest.permission.ACTIVITY_RECOGNITION)
            ) {
                context.stopService(intent)
                controller.sensorStatus("Для работы в фоне разрешите доступ к пульсу или активности")
            } else {
                try {
                    context.startForegroundService(intent)
                } catch (_: RuntimeException) {
                    controller.sensorStatus("Откройте тренировку для возобновления измерений")
                }
            }
        }
    }
}
