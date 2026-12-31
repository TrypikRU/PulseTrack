package com.example.pulsetrack.wear

import android.app.Application
import android.util.AtomicFile
import com.example.pulsetrack.watch.LinkListener
import com.example.pulsetrack.watch.WatchLink
import com.example.pulsetrack.watch.exchange
import com.example.pulsetrack.workout.WatchPoint
import com.example.pulsetrack.workout.Workout
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json
import java.io.File
import java.io.IOException
import kotlin.time.Duration.Companion.seconds

class WearApp : Application() {
    internal val controller by lazy { WearController(this) }

    override fun onCreate() {
        super.onCreate()
        controller
    }
}

class WearListener : LinkListener() {
    override fun refresh() = (application as WearApp).controller.refresh()
}

internal data class WatchState(
    val workout: Workout? = null,
    val names: Map<String, String> = emptyMap(),
    val connected: Boolean = false,
    val pending: Int = 0,
    val sensor: String = "",
    val bpm: Int? = null,
    val average: Int? = null,
    val maximum: Int? = null,
    val conflict: String? = null,
    val ready: Boolean = false,
)

internal class WearController(
    app: Application,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val store = JournalStore(app)
    private val link = WatchLink(app, app.getString(R.string.phone_capability))
    private val changes = Channel<(Journal) -> Journal>(Channel.UNLIMITED)
    private val sends = Channel<Unit>(Channel.CONFLATED)
    private val reads = Channel<Unit>(Channel.CONFLATED)
    private val ui = MutableStateFlow(WatchState())
    val state = ui.asStateFlow()
    private val offline = { ui.update { it.copy(connected = false) } }

    @Volatile private var journal = Journal()

    init {
        try {
            journal = store.read()
            ui.update { it.render(journal) }
        } catch (_: Exception) {
            ui.update { it.copy(conflict = "Не удалось открыть журнал часов") }
        }
        if (state.value.ready) launchWorkers()
    }

    private fun launchWorkers() {
        scope.launch {
            for (change in changes) {
                val previous = journal
                val next = change(previous)
                if (previous == next) continue
                try {
                    store.persist(next)
                    journal = next
                    ui.update { it.render(next) }
                    if (next.queue.firstOrNull() != previous.queue.firstOrNull()) sends.trySend(Unit)
                } catch (_: IOException) {
                    ui.update { it.copy(conflict = "Не удалось сохранить действие на часах") }
                }
            }
        }
        scope.launch {
            sends.receiveAsFlow().collect { exchange(offline) { link.publish(journal.queue.firstOrNull()) } }
        }
        scope.launch {
            reads.receiveAsFlow().collect {
                exchange(offline) {
                    val connected = link.connected(false)
                    ui.update { it.copy(connected = connected) }
                    link.frame()?.let { frame -> changes.send { it.receive(frame) } }
                }
            }
        }
        link.observe { online ->
            ui.update { it.copy(connected = online) }
            if (online) retry()
        }
        retry()
        scope.launch {
            while (isActive) {
                delay(30.seconds)
                if (journal.queue.isNotEmpty()) retry()
            }
        }
    }

    fun retry() {
        refresh()
        sends.trySend(Unit)
        scope.launch { exchange(offline) { link.connected(true) } }
    }

    fun refresh() {
        reads.trySend(Unit)
    }

    fun sensorStatus(text: String) = ui.update { it.copy(sensor = text, bpm = if (text.isBlank()) it.bpm else null) }

    fun sample(
        workoutId: String,
        time: Long,
        bpm: Int,
    ) {
        changes.trySend { it.sample(workoutId, WatchPoint(time, bpm)) }
    }

    fun start() {
        changes.trySend { it.start(System.currentTimeMillis()) }
    }

    fun complete(id: String) {
        changes.trySend { it.complete(id, System.currentTimeMillis()) }
    }

    fun skip() {
        val id = state.value.workout?.restSetId
        changes.trySend { it.skip(id, System.currentTimeMillis()) }
    }

    fun finish() {
        changes.trySend { it.finish(System.currentTimeMillis()) }
    }

    fun dismiss() {
        changes.trySend { it.dismiss() }
        retry()
    }
}

private class JournalStore(
    app: Application,
) {
    private val file = AtomicFile(File(app.noBackupFilesDir, "workout.json"))
    private val json = Json { ignoreUnknownKeys = true }

    fun read(): Journal =
        if (file.baseFile.exists()) json.decodeFromString<Journal>(file.readFully().decodeToString()) else Journal()

    fun persist(value: Journal) {
        val bytes = json.encodeToString(value).encodeToByteArray()
        val stream = file.startWrite()
        try {
            stream.write(bytes)
            file.finishWrite(stream)
        } catch (error: IOException) {
            file.failWrite(stream)
            throw error
        }
    }
}

private fun WatchState.render(saved: Journal): WatchState =
    copy(
        workout = saved.workout,
        names = saved.names,
        pending = saved.queue.size,
        sensor = if (workout?.id == saved.workout?.id) sensor else "",
        bpm = saved.last?.bpm,
        average = saved.count.takeIf { it > 0 }?.let { (saved.sum / it).toInt() },
        maximum = saved.maximum,
        conflict = saved.warning,
        ready = true,
    )
