package com.example.pulsetrack

import android.content.Context
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.pulsetrack.health.Pulse
import com.example.pulsetrack.watch.*
import com.example.pulsetrack.workout.*
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import javax.inject.Inject
import javax.inject.Singleton

class PhoneListener : LinkListener() {
    override fun refresh() = (application as PulseTrackApplication).watch.refresh()
}

@Singleton
class PhoneWatchBridge @Inject constructor(
    @ApplicationContext context: Context,
    db: WorkoutDatabase,
    private val workouts: WorkoutStore,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val link = WatchLink(context, "pulsetrack_watch")
    private val mutex = Mutex()
    val store = WearStore(db)
    val connected = MutableStateFlow(false)
    val warning = MutableStateFlow<String?>(null)

    fun start() {
        link.observe {
            connected.value = it
            if (it) refresh(true)
        }
        scope.launch {
            workouts.data.map { it.plan() }.distinctUntilChanged().collect { refresh() }
        }
    }

    fun refresh(request: Boolean = false) {
        scope.launch {
            mutex.withLock {
                exchange({ connected.value = false }) {
                    connected.value = link.connected(request)
                    val receipt = link.command()?.let { store.accept(it) }
                    receipt?.warning?.let { warning.value = it }
                    link.publish(Frame(workouts.data.first().plan(), receipt))
                }
            }
        }
    }

    private fun TrainingData.plan(): PhonePlan {
        val latest = history.firstOrNull()
        val ids = (current?.lifts.orEmpty() + latest?.lifts.orEmpty()).map { it.exerciseId }.toSet()
        return PhonePlan(current, exercises.filter { it.id in ids }.associate { it.id to it.name }, latest)
    }
}

@Composable
internal fun WatchPanel(bridge: PhoneWatchBridge, current: Workout?) {
    val connected by bridge.connected.collectAsStateWithLifecycle()
    val warning by bridge.warning.collectAsStateWithLifecycle()
    HorizontalDivider()
    Text("PulseTrack Wear", style = MaterialTheme.typography.titleLarge)
    Text(if (connected) "Часы на связи" else "Нет связи. Откройте PulseTrack Wear на сопряжённых часах.")
    Text("План передаётся на часы автоматически. Подходы и пульс сохраняются при восстановлении связи.",
        style = MaterialTheme.typography.bodyMedium)
    warning?.let { Text(it, color = MaterialTheme.colorScheme.error) }
    current?.let { WatchPulse(bridge, it.id) }
    OutlinedButton({
        bridge.warning.value = null
        bridge.refresh(true)
    }) { Text("Проверить связь") }
}

@Composable
internal fun WatchPulse(bridge: PhoneWatchBridge, id: String) {
    val points by remember(id, bridge) { bridge.store.points(id) }.collectAsStateWithLifecycle(emptyList())
    val samples = remember(points) { points.map { Pulse(it.time, it.bpm) } }
    if (samples.isEmpty()) return
    Text("Пульс · PulseTrack Wear", style = MaterialTheme.typography.titleMedium)
    Text("Средний ${samples.map { it.bpm }.average().toInt()} · максимум ${samples.maxOf { it.bpm }} уд/мин")
    PulseChart(samples, samples.first().time, samples.last().time, "Начало" to "Конец")
}
