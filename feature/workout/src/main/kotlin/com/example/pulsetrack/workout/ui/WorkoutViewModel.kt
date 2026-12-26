package com.example.pulsetrack.workout.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.pulsetrack.workout.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

internal enum class SaveStatus { Ready, Saving, Closing, Unsaved }

class WorkoutViewModel(private val store: WorkoutStore) : ViewModel() {
    private val state = MutableStateFlow<TrainingData?>(null)
    val data = state.asStateFlow()
    private val notices = MutableSharedFlow<String>(
        extraBufferCapacity = 4, onBufferOverflow = BufferOverflow.DROP_OLDEST,
    )
    val messages = notices.asSharedFlow()
    private val status = MutableStateFlow(SaveStatus.Ready)
    internal val saveStatus = status.asStateFlow()
    private val failure = MutableStateFlow(false)
    val failed = failure.asStateFlow()
    private val writes = Mutex()
    private var observing: Job? = null
    private var revision = 0L
    // Room may deliver an older snapshot after the suspending write has returned.
    private var awaitingSnapshot = false

    init { load() }

    fun load() {
        observing?.cancel()
        failure.value = false
        observing = viewModelScope.launch {
            try {
                store.seed()
                store.data.collect { snapshot ->
                    val local = state.value?.current
                    if (snapshot.current == local) awaitingSnapshot = false
                    state.value = if (awaitingSnapshot || status.value != SaveStatus.Ready)
                        snapshot.copy(current = local) else snapshot
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                failure.value = true
            }
        }
    }

    private fun write(
        onFailure: () -> Unit = { notices.tryEmit("Не удалось записать изменения. Повторите действие.") },
        operation: suspend () -> Unit,
    ) {
        viewModelScope.launch {
            writes.withLock {
                try {
                    operation()
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    onFailure()
                }
            }
        }
    }

    private fun save(value: Workout) {
        awaitingSnapshot = true
        status.value = SaveStatus.Saving
        state.update { it?.copy(current = value) }
        val version = ++revision
        write(onFailure = {
            if (version == revision) status.value = SaveStatus.Unsaved
        }) {
            if (version != revision) return@write
            store.saveCurrent(value)
            if (version == revision) status.value = SaveStatus.Ready
        }
    }

    internal fun retrySave() {
        if (status.value == SaveStatus.Unsaved) state.value?.current?.let(::save)
    }

    fun create(from: Workout? = null) {
        if (status.value != SaveStatus.Closing && state.value?.current == null) {
            save(from?.asPlan() ?: Workout(name = "Моя тренировка"))
        }
    }

    fun change(transform: (Workout) -> Workout) {
        val current = state.value?.current ?: return
        val updated = transform(current).withValidRest()
        if (updated != current) save(updated)
    }

    fun toggle(setId: String) = change { it.toggleSet(setId, System.currentTimeMillis()) }
    fun start() = change {
        if (it.startedAt == null && it.name.isNotBlank() && it.lifts.isNotEmpty())
            it.copy(startedAt = System.currentTimeMillis(), name = it.name.trim()) else it
    }

    fun add(exercise: Exercise) = change { it.copy(lifts = it.lifts + Lift(exerciseId = exercise.id)) }

    fun close(finish: Boolean) {
        val current = state.value?.current ?: return
        val result = if (finish) current.finishAt(System.currentTimeMillis()) else null
        awaitingSnapshot = true
        status.value = SaveStatus.Closing
        revision++
        state.update { it?.copy(current = null) }
        write(onFailure = {
            state.update { it?.copy(current = current) }
            status.value = SaveStatus.Unsaved
            notices.tryEmit("Действие не выполнено. Тренировка осталась открытой.")
        }) {
            if (result == null) store.discardCurrent() else {
                store.finish(result)
                notices.tryEmit("Тренировка сохранена в истории")
            }
            status.value = SaveStatus.Ready
        }
    }

    fun saveTemplate(title: String) {
        val data = state.value ?: return
        val template = data.current?.asPlan(title) ?: return
        val existing = data.templates.find { it.name.equals(template.name, ignoreCase = true) }
        write {
            store.saveTemplate(template.copy(id = existing?.id ?: template.id))
            notices.tryEmit("Шаблон сохранён")
        }
    }

    fun deleteTemplate(id: String) = write { store.deleteTemplate(id) }
    fun saveExercise(item: Exercise) = write { store.saveExercise(item) }
}
