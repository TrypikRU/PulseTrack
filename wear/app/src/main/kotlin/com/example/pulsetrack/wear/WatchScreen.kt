package com.example.pulsetrack.wear

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.rotary.onRotaryScrollEvent
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import androidx.wear.compose.material3.Button
import androidx.wear.compose.material3.ButtonDefaults
import androidx.wear.compose.material3.MaterialTheme
import androidx.wear.compose.material3.Text
import com.example.pulsetrack.workout.Workout
import com.example.pulsetrack.workout.completedSets
import com.example.pulsetrack.workout.durationText
import com.example.pulsetrack.workout.totalSets
import com.example.pulsetrack.workout.weightText
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.time.Duration.Companion.milliseconds

private val Mint = Color(0xFF80F5CB)
private val Rose = Color(0xFFFF9DA7)
private val Secondary = Color(0xFFB8C6C4)
private val Surface = Color(0xFF202C2B)

@Composable
internal fun WatchScreen(
    state: WatchState,
    start: () -> Unit,
    complete: (String) -> Unit,
    skip: () -> Unit,
    finish: () -> Unit,
    dismiss: () -> Unit,
    permissions: () -> Unit,
    retry: () -> Unit,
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
                    SyncStatus(state, retry)
                    Summary(workout, state)
                    Action("Готово", "watchDismiss", state.ready, click = dismiss)
                }
            confirm ->
                WatchPage {
                    Heading("Завершить тренировку?")
                    Caption("Подходы · ${workout.completedSets} из ${workout.totalSets}")
                    Action("Завершить", "watchConfirm", state.ready && workout.completedSets > 0, Rose) {
                        confirming = null
                        finish()
                    }
                    Action("Назад", "watchCancel", color = Surface) { confirming = null }
                }
            showActive ->
                ActiveWorkout(
                    workout,
                    state,
                    complete,
                    skip,
                    { confirming = workout.id },
                    permissions,
                    retry,
                )
            else ->
                WatchPage {
                    Heading("PulseTrack")
                    Connection(state.connected)
                    if (active) {
                        Caption(workout.name, Color.White)
                        Caption("Подходы · ${workout.completedSets} из ${workout.totalSets}")
                        Action("Продолжить", "watchResume", state.ready) { openedId = workout.id }
                    } else {
                        Caption(workout?.name ?: "Приседания · 3 × 10", Color.White)
                        Action(
                            "Начать",
                            "watchStart",
                            state.ready && workout?.totalSets != 0 && workout?.name?.isBlank() != true,
                        ) {
                            starting = true
                            start()
                        }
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
                    SyncStatus(state, retry)
                    SensorStatus(state, permissions)
                }
        }
    }
}

@Composable
private fun ActiveWorkout(
    workout: Workout,
    state: WatchState,
    complete: (String) -> Unit,
    skip: () -> Unit,
    confirm: () -> Unit,
    permissions: () -> Unit,
    retry: () -> Unit,
) {
    val owner = LocalLifecycleOwner.current
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(owner, workout.restUntil) {
        owner.lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) {
                now = System.currentTimeMillis()
                val remaining = (workout.restUntil ?: 0L) - now
                val nextTick = if (remaining > 0) (remaining - 1) % 1000 + 1 else 1000L
                delay(nextTick.milliseconds)
            }
        }
    }
    val remaining = (workout.restUntil ?: 0L) - now
    val lift = workout.lifts.firstOrNull { it.sets.any { set -> !set.done } }
    val set = lift?.sets?.first { !it.done }
    val elapsed = durationText((now - requireNotNull(workout.startedAt)) / 1000)
    key(remaining > 0, set?.id) {
        WatchPage {
            if (remaining > 0) {
                val rest = workout.lifts.find { it.sets.any { set -> set.id == workout.restSetId } }
                RestClock(remaining, rest?.restSeconds ?: 0)
                Action("Пропустить", "watchSkip", state.ready, click = skip)
            }
            Caption(
                "♥ ${state.bpm ?: "—"}  ·  $elapsed",
                Rose,
                "Пульс ${state.bpm?.let { "$it ударов в минуту" } ?: "недоступен"}. Длительность $elapsed",
            )
            if (lift != null && set != null) {
                if (remaining > 0) Caption("Далее", Mint)
                Heading(state.exercise(lift.exerciseId))
                Caption("Подход ${lift.sets.indexOf(set) + 1} из ${lift.sets.size}")
                Caption("${set.reps} × ${weightText(set.kg)} кг", Mint)
                if (remaining <= 0) {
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
            Action("Завершить", "watchFinish", state.ready && workout.completedSets > 0, Surface, confirm)
            Connection(state.connected)
            SyncStatus(state, retry)
            SensorStatus(state, permissions)
        }
    }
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

@Composable
private fun Connection(connected: Boolean) {
    if (connected) Caption("Телефон на связи", Mint) else Caption("Без связи с телефоном")
}

@Composable
private fun SyncStatus(
    state: WatchState,
    retry: () -> Unit,
) {
    state.conflict?.let { Caption(it, Rose) }
    if (state.pending > 0) {
        Caption("В очереди · ${state.pending}")
        Action("Повторить", "watchRetry", state.ready, Surface, retry)
    }
}

@Composable
private fun SensorStatus(
    state: WatchState,
    permissions: () -> Unit,
) {
    if (state.sensor.isNotBlank()) Caption(state.sensor)
    Action("Разрешения", "watchPermissions", state.ready, Surface, permissions)
}

@Composable
private fun WatchPage(content: @Composable () -> Unit) {
    val scroll = rememberScrollState()
    val focus = remember { FocusRequester() }
    val scope = rememberCoroutineScope()
    Column(
        Modifier
            .fillMaxSize()
            .background(Color.Black)
            .onRotaryScrollEvent {
                scope.launch { scroll.scrollBy(it.verticalScrollPixels) }
                true
            }.focusRequester(focus)
            .focusable()
            .verticalScroll(scroll)
            .padding(vertical = 28.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(5.dp, Alignment.CenterVertically),
    ) { content() }
    LaunchedEffect(focus) { focus.requestFocus() }
}

@Composable
private fun Action(
    title: String,
    tag: String,
    enabled: Boolean = true,
    color: Color = Mint,
    click: () -> Unit,
) {
    Button(
        onClick = click,
        enabled = enabled,
        modifier = Modifier.fillMaxWidth(.8f).heightIn(min = 48.dp).testTag(tag),
        colors =
            ButtonDefaults.buttonColors(
                containerColor = color,
                contentColor = if (color == Surface) Color.White else Color.Black,
            ),
    ) {
        Text(
            title,
            Modifier.fillMaxWidth(),
            textAlign = TextAlign.Center,
            fontSize = 14.sp,
            lineHeight = 17.sp,
            maxLines = 2,
        )
    }
}

@Composable
private fun Heading(value: String) {
    Text(
        value,
        Modifier.fillMaxWidth(.8f),
        color = Color.White,
        textAlign = TextAlign.Center,
        fontWeight = FontWeight.Bold,
        fontSize = 18.sp,
        lineHeight = 21.sp,
    )
}

@Composable
private fun Caption(
    value: String,
    color: Color = Secondary,
    description: String? = null,
) {
    Text(
        value,
        Modifier.fillMaxWidth(.8f).semantics {
            if (description != null) contentDescription = description
        },
        color = color,
        textAlign = TextAlign.Center,
        fontSize = 14.sp,
        lineHeight = 17.sp,
    )
}
