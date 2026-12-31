package com.example.pulsetrack.wear

import android.annotation.SuppressLint
import android.content.Context
import android.os.SystemClock
import android.util.Log
import androidx.health.services.client.ExerciseClient
import androidx.health.services.client.ExerciseUpdateCallback
import androidx.health.services.client.HealthServices
import androidx.health.services.client.clearUpdateCallback
import androidx.health.services.client.data.Availability
import androidx.health.services.client.data.DataType
import androidx.health.services.client.data.DataTypeAvailability
import androidx.health.services.client.data.ExerciseConfig
import androidx.health.services.client.data.ExerciseInfo
import androidx.health.services.client.data.ExerciseLapSummary
import androidx.health.services.client.data.ExerciseTrackedStatus
import androidx.health.services.client.data.ExerciseType
import androidx.health.services.client.data.ExerciseUpdate
import androidx.health.services.client.data.HeartRateAccuracy
import androidx.health.services.client.endExercise
import androidx.health.services.client.getCapabilities
import androidx.health.services.client.getCurrentExerciseInfo
import androidx.health.services.client.startExercise
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.time.Duration.Companion.seconds

private val requestTimeout = 10.seconds
private val cleanupTimeout = 5.seconds

internal class SensorSession(
    private val context: Context,
    private val controller: WearController,
    private val id: String,
) : ExerciseUpdateCallback {
    private val stopped = CompletableDeferred<Unit>()
    private val registered = CompletableDeferred<Unit>()
    private val bootTime = System.currentTimeMillis() - SystemClock.elapsedRealtime()

    suspend fun run() {
        try {
            sessionLock.withLock { track() }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: SecurityException) {
            controller.sensorStatus("Проверьте разрешения на пульс и активность")
        } catch (_: Exception) {
            controller.sensorStatus("Health Services недоступен. Откройте тренировку повторно")
        }
    }

    // Health Services 1.1 marks the status annotation as library-only, including
    // the three constants used in the official ExerciseClient lifecycle guide.
    @SuppressLint("RestrictedApi")
    private suspend fun track() {
        controller.sensorStatus("Поиск пульса…")
        val client = HealthServices.getClient(context).exerciseClient
        val type = supportedType(client) ?: return
        var owned = false
        try {
            val info = register(client)
            if (info == null || stopped.isCompleted) return
            when (info.exerciseTrackedStatus) {
                ExerciseTrackedStatus.NO_EXERCISE_IN_PROGRESS -> {
                    withContext(NonCancellable) {
                        owned = client.startTracking(type)
                    }
                    if (!owned) controller.sensorStatus("Не удалось запустить измерение пульса")
                }
                ExerciseTrackedStatus.OWNED_EXERCISE_IN_PROGRESS -> owned = true
                ExerciseTrackedStatus.OTHER_APP_IN_PROGRESS ->
                    controller.sensorStatus("Тренировку ведёт другое приложение")
                else -> controller.sensorStatus("Не удалось определить состояние Health Services")
            }
            if (owned) stopped.await()
        } finally {
            stopped.complete(Unit)
            withContext(NonCancellable) {
                cleanup("остановить измерение") {
                    if (owned &&
                        client.getCurrentExerciseInfo().exerciseTrackedStatus ==
                        ExerciseTrackedStatus.OWNED_EXERCISE_IN_PROGRESS
                    ) {
                        client.endExercise()
                    }
                }
                cleanup("отключить получение данных") { client.clearUpdateCallback(this@SensorSession) }
            }
        }
    }

    private suspend fun supportedType(client: ExerciseClient): ExerciseType? {
        val capabilities = withTimeoutOrNull(requestTimeout) { client.getCapabilities() }
        if (capabilities == null) {
            controller.sensorStatus("Health Services не отвечает")
            return null
        }
        val choices = listOf(ExerciseType.STRENGTH_TRAINING, ExerciseType.WEIGHTLIFTING, ExerciseType.WORKOUT)
        val type =
            choices.firstOrNull {
                capabilities.typeToCapabilities[it]?.supportedDataTypes?.contains(DataType.HEART_RATE_BPM) == true
            }
        if (type == null) controller.sensorStatus("Измерение пульса недоступно на этих часах")
        return type
    }

    private suspend fun register(client: ExerciseClient): ExerciseInfo? {
        client.setUpdateCallback(this)
        if (withTimeoutOrNull(requestTimeout) { registered.await() } == null) {
            controller.sensorStatus("Нет ответа от Health Services")
            return null
        }
        val info = withTimeoutOrNull(requestTimeout) { client.getCurrentExerciseInfo() }
        if (info == null) controller.sensorStatus("Health Services не отвечает")
        return info
    }

    private suspend fun cleanup(
        action: String,
        block: suspend () -> Unit,
    ) {
        try {
            if (withTimeoutOrNull(cleanupTimeout) { block() } == null) {
                Log.w("SensorSession", "Истекло время ожидания. Не удалось $action")
            }
        } catch (_: Exception) {
            Log.w("SensorSession", "Не удалось $action")
        }
    }

    override fun onRegistered() {
        registered.complete(Unit)
    }

    override fun onRegistrationFailed(throwable: Throwable) {
        registered.completeExceptionally(throwable)
        if (stopped.complete(Unit)) controller.sensorStatus("Связь с датчиком прервана")
    }

    override fun onLapSummaryReceived(lapSummary: ExerciseLapSummary) = Unit

    override fun onAvailabilityChanged(
        dataType: DataType<*, *>,
        availability: Availability,
    ) {
        if (dataType != DataType.HEART_RATE_BPM || stopped.isCompleted) return
        controller.sensorStatus(
            when (availability) {
                DataTypeAvailability.UNAVAILABLE_DEVICE_OFF_BODY -> "Наденьте часы плотнее"
                DataTypeAvailability.UNAVAILABLE -> "Датчик пульса недоступен"
                DataTypeAvailability.AVAILABLE -> ""
                else -> "Поиск пульса…"
            },
        )
    }

    override fun onExerciseUpdateReceived(update: ExerciseUpdate) {
        if (stopped.isCompleted) return
        val start =
            controller.state.value.workout
                ?.takeIf { it.id == id && it.finishedAt == null }
                ?.startedAt ?: return
        val state = update.exerciseStateInfo.state
        for (point in update.latestMetrics.getData(DataType.HEART_RATE_BPM)) {
            val quality = (point.accuracy as? HeartRateAccuracy)?.sensorStatus
            if (quality == HeartRateAccuracy.SensorStatus.NO_CONTACT ||
                quality == HeartRateAccuracy.SensorStatus.UNRELIABLE
            ) {
                controller.sensorStatus("Нет надёжного сигнала пульса")
                continue
            }
            val timestamp = bootTime + point.timeDurationFromBoot.toMillis()
            measuredBpm(start, timestamp, point.value)?.let { bpm ->
                controller.sensorStatus("")
                controller.sample(id, timestamp, bpm)
            }
        }
        if (state.isEnded || state.isEnding) {
            controller.sensorStatus("Измерение прервано. Откройте тренировку повторно")
            stopped.complete(Unit)
        } else if (state.isPaused) {
            controller.sensorStatus("Измерение приостановлено")
        }
    }

    private companion object {
        // A previous Service instance may still be unregistering when Android starts its successor.
        val sessionLock = Mutex()
    }
}

private suspend fun ExerciseClient.startTracking(type: ExerciseType): Boolean {
    val config =
        ExerciseConfig
            .builder(type)
            .setDataTypes(setOf(DataType.HEART_RATE_BPM))
            .setIsGpsEnabled(false)
            .setIsAutoPauseAndResumeEnabled(false)
            .build()
    return withTimeoutOrNull(requestTimeout) {
        startExercise(config)
        true
    } ?: false
}
