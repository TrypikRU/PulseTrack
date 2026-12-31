package com.example.pulsetrack

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.example.pulsetrack.sync.SyncEngine
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import java.time.Duration

private const val SYNC_INTERVAL_MINUTES = 15L
private const val INITIAL_BACKOFF_SECONDS = 30L

private const val PERIODIC = "pulse.periodic"
private const val UPLOAD = "pulse.changes"
private val online = Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()

class SyncWorker(
    context: Context,
    params: WorkerParameters,
) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val engine = (applicationContext as PulseTrackApplication).engine
        val issue = engine.sync(onlyPending = UPLOAD in tags && runAttemptCount == 0)
        return when {
            issue == null -> Result.success()
            issue.retry -> Result.retry()
            else -> Result.failure()
        }
    }
}

internal fun observeSync(
    context: Context,
    engine: SyncEngine,
) {
    CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
        engine.restore()
        val manager = WorkManager.getInstance(context)
        val connected = engine.status.map { it.connected }.distinctUntilChanged()
        launch {
            connected.collect { enabled ->
                if (enabled) {
                    val request =
                        PeriodicWorkRequestBuilder<SyncWorker>(Duration.ofMinutes(SYNC_INTERVAL_MINUTES))
                            .setConstraints(online)
                            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, Duration.ofSeconds(INITIAL_BACKOFF_SECONDS))
                            .build()
                    manager.enqueueUniquePeriodicWork(PERIODIC, ExistingPeriodicWorkPolicy.KEEP, request)
                } else {
                    manager.cancelUniqueWork(PERIODIC)
                    manager.cancelUniqueWork(UPLOAD)
                }
            }
        }
        combine(connected, engine.queue) { enabled, state ->
            if (enabled && state.pending > 0) state.revision else null
        }.distinctUntilChanged().collect { revision ->
            if (revision != null) {
                val request =
                    OneTimeWorkRequestBuilder<SyncWorker>()
                        .addTag(UPLOAD)
                        .setConstraints(online)
                        .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, Duration.ofSeconds(INITIAL_BACKOFF_SECONDS))
                        .build()
                // Preserve edits enqueued as the previous worker exits. Empty follow-ups skip HTTP.
                manager.enqueueUniqueWork(UPLOAD, ExistingWorkPolicy.APPEND_OR_REPLACE, request)
            }
        }
    }
}
