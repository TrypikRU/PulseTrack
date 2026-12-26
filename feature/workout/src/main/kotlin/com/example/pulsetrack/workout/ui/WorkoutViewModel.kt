package com.example.pulsetrack.workout.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.pulsetrack.workout.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

class WorkoutViewModel(private val store: WorkoutStore) : ViewModel() {
    private val state = MutableStateFlow<TrainingData?>(null)
    val data = state.asStateFlow()
    private val notices = Channel<String>(Channel.BUFFERED)
    val messages = notices.receiveAsFlow()
    private val failure = MutableStateFlow(false)
    val failed = failure.asStateFlow()
    private val writes = Mutex()
    private var observing: Job? = null
    private var revision = 0L
    private var pending: Workout? = null
    private var saving = false

    init { load() }

    fun load() {
        observing?.cancel()
        failure.value = false
        observing = viewModelScope.launch {
            try {
                store.seed()
                store.data.collect { snapshot ->
                    // Keep text input responsive while a previous version is being committed.
                    if (snapshot.current == pending) saving = false
                    state.value = if (saving) snapshot.copy(current = pending) else snapshot
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                failure.value = true
            }
        }
    }

    private fun write(operation: suspend () -> Unit) {
        viewModelScope.launch {
            writes.withLock {
                try {
                    operation()
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    notices.trySend("Изменения не сохранены. Проверьте свободное место и повторите.")
                    saving = false
                    load()
                }
            }
        }
    }

    private fun save(value: Workout) {
        pending = value
        saving = true
        state.update { it?.copy(current = value) }
        val version = ++revision
        write {
            if (version == revision) store.saveCurrent(value)
        }
    }

    fun create(from: Workout? = null) {
        if (state.value?.current == null) save(from?.asPlan() ?: Workout(name = "Моя тренировка"))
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
        pending = null
        saving = true
        revision++
        state.update { it?.copy(current = null) }
        write {
            if (result == null) store.discardCurrent() else {
                store.finish(result)
                notices.trySend("Тренировка сохранена в истории")
            }
        }
    }

    fun saveTemplate(title: String) {
        val data = state.value ?: return
        val template = data.current?.asPlan(title) ?: return
        val existing = data.templates.find { it.name.equals(template.name, ignoreCase = true) }
        write {
            store.saveTemplate(template.copy(id = existing?.id ?: template.id))
            notices.trySend("Шаблон сохранён")
        }
    }

    fun deleteTemplate(id: String) = write { store.deleteTemplate(id) }
    fun saveExercise(item: Exercise) = write { store.saveExercise(item) }
}
