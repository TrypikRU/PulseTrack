package com.example.pulsetrack

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.pulsetrack.health.Access
import com.example.pulsetrack.health.Availability
import com.example.pulsetrack.health.HealthRepository
import com.example.pulsetrack.health.HealthState
import com.example.pulsetrack.health.LocalSession
import com.example.pulsetrack.health.Metric
import com.example.pulsetrack.workout.WorkoutStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.mapNotNull
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

@OptIn(ExperimentalCoroutinesApi::class)
internal class HealthModel(
    private val repository: HealthRepository,
    workouts: WorkoutStore,
) : ViewModel() {
    private val history =
        workouts.data
            .map { data ->
                data.history.mapNotNull {
                    LocalSession(
                        it.id,
                        it.name,
                        it.startedAt ?: return@mapNotNull null,
                        it.finishedAt ?: return@mapNotNull null,
                    )
                }
            }.distinctUntilChanged()
    private val access = MutableStateFlow<Access?>(null)
    private val demoMode = MutableStateFlow(false)
    private val busy = MutableStateFlow(false)
    private val message = MutableStateFlow<String?>(null)

    private val snapshots =
        combine(demoMode, access) { demo, permissions ->
            demo to if (demo) Access(Availability.READY, Metric.entries.toSet()) else permissions
        }.distinctUntilChanged().flatMapLatest { (demo, permissions) ->
            if (permissions == null) {
                flowOf(HealthState())
            } else {
                repository
                    .observe(demo, permissions, history)
                    .onStart { emit(HealthState(demo = demo, access = permissions)) }
                    .catch {
                        emit(
                            HealthState(
                                demo = demo,
                                access = permissions,
                                message = "Ошибка чтения локального импорта",
                            ),
                        )
                    }
            }
        }

    val state =
        combine(snapshots, busy, message) { data, working, notice ->
            data.copy(busy = working, message = data.message ?: notice)
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), HealthState())

    fun refresh() {
        viewModelScope.launch {
            access.value =
                try {
                    repository.access()
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    Access(Availability.UNAVAILABLE)
                }
        }
    }

    fun demo(enabled: Boolean) {
        if (busy.value) return
        message.value = null
        demoMode.value = enabled
    }

    private fun perform(action: suspend (Boolean) -> String) {
        if (!busy.compareAndSet(expect = false, update = true)) return
        message.value = null
        viewModelScope.launch {
            try {
                message.value = action(demoMode.value)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                message.value = "Операция не выполнена. Проверьте доступ и повторите."
                refresh()
            } finally {
                busy.value = false
            }
        }
    }

    fun importNow() =
        perform { demo ->
            val result = repository.import(demo, if (demo) history.first().maxByOrNull { it.end } else null)
            if (!demo) access.value = result.access
            when {
                result.access.granted.isEmpty() -> "Нет доступа к записям. Проверьте разрешения."
                result.failed.isNotEmpty() ->
                    "Часть данных не обновилась. " +
                        "В диагностике можно проверить дату импорта каждого показателя."
                result.count == 0 -> "За 30 дней доступных записей не найдено."
                else -> "Импорт завершён. Получено записей — ${result.count}."
            }
        }

    fun clear() =
        perform { demo ->
            repository.clear(demo)
            "Импорт и связи удалены. Исходные тренировки сохранены."
        }

    fun link(
        sessionId: String,
        workoutId: String?,
    ) = perform { demo ->
        val current = state.value
        check(current.demo == demo && Metric.SESSION in current.access?.granted.orEmpty())
        val session = current.sessions.single { it.record.id == sessionId }
        val workout =
            workoutId?.let { id ->
                check(session.canLink)
                val chosen = current.available.single { it.id == id }
                check(chosen in history.first())
                chosen
            }
        repository.link(demo, session.record, workout)
        if (workout == null) "Связь удалена." else "Тренировки связаны. Обе исходные записи сохранены."
    }
}
