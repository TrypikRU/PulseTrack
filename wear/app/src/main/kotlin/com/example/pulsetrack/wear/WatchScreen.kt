package com.example.pulsetrack.wear

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.LongState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import androidx.wear.compose.material3.MaterialTheme
import com.example.pulsetrack.workout.Lift
import com.example.pulsetrack.workout.LiftSet
import com.example.pulsetrack.workout.Workout
import com.example.pulsetrack.workout.completedSets
import com.example.pulsetrack.workout.durationText
import com.example.pulsetrack.workout.totalSets
import com.example.pulsetrack.workout.weightText
import kotlinx.coroutines.delay
import kotlin.time.Duration.Companion.milliseconds

@Composable
internal fun WatchScreen(
    state: WatchState,
    actions: WatchActions,
) {
    val workout = state.workout
    var starting by rememberSaveable { mutableStateOf(false) }
    var openedId by rememberSaveable { mutableStateOf<String?>(null) }
    var confirming by rememberSaveable { mutableStateOf<String?>(null) }
    val active = workout?.startedAt != null && workout.finishedAt == null
    LaunchedEffect(active, workout?.id, starting) {
        if (active && starting) {
            openedId = workout.id
            starting = false
        }
    }
    val showActive = active && (starting || openedId == workout.id)
    val confirm = showActive && confirming == workout.id
    BackHandler(enabled = confirm) { confirming = null }
    MaterialTheme {
        when {
            workout?.finishedAt != null ->
                WatchPage {
                    SyncStatus(state, actions.retry)
                    Summary(workout, state)
                    Action("Готово", "watchDismiss", state.ready, click = actions.dismiss)
                }
            confirm ->
                WatchPage {
                    Heading("Завершить тренировку?")
                    Caption("Подходы · ${workout.completedSets} из ${workout.totalSets}")
                    Action("Завершить", "watchConfirm", state.ready && workout.completedSets > 0, Rose) {
                        confirming = null
                        actions.finish()
                    }
                    Action("Назад", "watchCancel", color = Surface) { confirming = null }
                }
            showActive -> ActiveWorkout(workout, state, actions) { confirming = workout.id }
            else ->
                Home(state, actions, { openedId = it }) {
                    starting = true
                    actions.start()
                }
        }
    }
}

@Composable
private fun Home(
    state: WatchState,
    actions: WatchActions,
    resume: (String) -> Unit,
    start: () -> Unit,
) {
    val workout = state.workout
    WatchPage {
        Heading("PulseTrack")
        Connection(state.connected)
        if (workout?.startedAt != null && workout.finishedAt == null) {
            Caption(workout.name, Color.White)
            Caption("Подходы · ${workout.completedSets} из ${workout.totalSets}")
            Action("Продолжить", "watchResume", state.ready) { resume(workout.id) }
        } else {
            Caption(workout?.name ?: "Приседания · 3 × 10", Color.White)
            Action(
                "Начать",
                "watchStart",
                state.ready && workout?.totalSets != 0 && workout?.name?.isBlank() != true,
                click = start,
            )
            Plan(state, workout)
        }
        SyncStatus(state, actions.retry)
        SensorStatus(state, actions.permissions)
    }
}

@Composable
private fun Plan(
    state: WatchState,
    workout: Workout?,
) {
    when {
        workout == null -> Caption("Или выберите план на телефоне")
        workout.name.isBlank() -> Caption("Назовите план на телефоне", Rose)
        workout.totalSets == 0 -> Caption("Добавьте подходы на телефоне", Rose)
        else ->
            workout.lifts.forEach { lift ->
                Caption("${state.exercise(lift.exerciseId)} · подходов ${lift.sets.size}")
            }
    }
}

@Composable
private fun ActiveWorkout(
    workout: Workout,
    state: WatchState,
    actions: WatchActions,
    confirm: () -> Unit,
) {
    val now = rememberClock(workout.restUntil)
    val resting by remember(workout.restUntil) { derivedStateOf { (workout.restUntil ?: 0L) > now.longValue } }
    val lift = workout.lifts.firstOrNull { it.sets.any { set -> !set.done } }
    val set = lift?.sets?.first { !it.done }
    key(resting, set?.id) {
        WatchPage {
            if (resting) {
                val rest = workout.lifts.find { it.sets.any { set -> set.id == workout.restSetId } }
                RestClock(requireNotNull(workout.restUntil) - now.longValue, rest?.restSeconds ?: 0)
                Action("Пропустить", "watchSkip", state.ready, click = actions.skip)
            }
            val elapsed = durationText((now.longValue - requireNotNull(workout.startedAt)) / 1000)
            Caption(
                "♥ ${state.bpm ?: "—"}  ·  $elapsed",
                Rose,
                "Пульс ${state.bpm?.let { "$it ударов в минуту" } ?: "недоступен"}. Длительность $elapsed",
            )

            SetDetails(state, lift, set, resting, actions.complete)
            Action("Завершить", "watchFinish", state.ready && workout.completedSets > 0, Surface, confirm)
            Connection(state.connected)
            SyncStatus(state, actions.retry)
            SensorStatus(state, actions.permissions)
        }
    }
}

@Composable
private fun SetDetails(
    state: WatchState,
    lift: Lift?,
    set: LiftSet?,
    resting: Boolean,
    complete: (String) -> Unit,
) {
    val workout = requireNotNull(state.workout)
    if (lift != null && set != null) {
        if (resting) Caption("Далее", Mint)
        Heading(state.exercise(lift.exerciseId))
        Caption("Подход ${lift.sets.indexOf(set) + 1} из ${lift.sets.size}")
        Caption("${set.reps} × ${weightText(set.kg)} кг", Mint)
        if (!resting) {
            Action("Выполнено", "watchComplete", state.ready) { complete(set.id) }
            val next =
                workout.lifts.firstOrNull { item ->
                    item.sets.any { !it.done && it.id != set.id }
                }
            Caption(
                when {
                    next == null -> "Далее · завершение"
                    lift.restSeconds > 0 -> "Далее · отдых ${durationText(lift.restSeconds.toLong())}"
                    next == lift -> "Далее · следующий подход"
                    else -> "Далее · ${state.exercise(next.exerciseId)}"
                },
            )
        }
    } else {
        Heading("Подходы выполнены")
    }
}

@Composable
private fun rememberClock(deadline: Long?): LongState {
    val owner = LocalLifecycleOwner.current
    val now = remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(owner, deadline) {
        owner.lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) {
                now.longValue = System.currentTimeMillis()
                val remaining = (deadline ?: 0L) - now.longValue
                val nextTick = if (remaining > 0) (remaining - 1) % 1000 + 1 else 1000L
                delay(nextTick.milliseconds)
            }
        }
    }

    return now
}

@Composable
private fun RestClock(
    remaining: Long,
    seconds: Int,
) {
    val diameter = with(LocalDensity.current) { 94.sp.toDp().coerceAtLeast(94.dp) }
    Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(vertical = 4.dp).size(diameter)) {
        Canvas(Modifier.fillMaxSize()) {
            val stroke = Stroke(width = 5.dp.toPx(), cap = StrokeCap.Round)
            drawCircle(Surface, style = stroke)
            val fraction = (remaining / (seconds.coerceAtLeast(1) * 1000f)).coerceIn(0f, 1f)
            drawArc(Mint, -90f, 360f * fraction, false, style = stroke)
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Caption("Отдых")
            Heading(durationText((remaining + 999) / 1000))
        }
    }
}

@Composable
private fun Summary(
    workout: Workout,
    state: WatchState,
) {
    Heading("Итоги")
    val end = requireNotNull(workout.finishedAt)
    Heading(durationText((end - (workout.startedAt ?: end)) / 1000))
    Caption("Пульс, уд/мин", Rose)
    Caption("Средний · ${state.average ?: "—"}")
    Caption("Максимум · ${state.maximum ?: "—"}")
    Caption("Подходы · ${workout.completedSets} из ${workout.totalSets}", Mint)
    workout.lifts.forEach { lift ->
        val done = lift.sets.count { it.done }
        if (done > 0) Caption("${state.exercise(lift.exerciseId)} · $done из ${lift.sets.size}", Color.White)
    }
    Connection(state.connected)
    if (state.pending == 0 && state.conflict == null) Caption("Синхронизировано", Mint)
}

private fun WatchState.exercise(id: String) = names[id] ?: "Упражнение"
