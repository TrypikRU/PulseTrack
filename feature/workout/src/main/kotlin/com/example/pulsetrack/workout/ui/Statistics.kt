package com.example.pulsetrack.workout.ui

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.Card
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.pulsetrack.workout.TrainingData
import com.example.pulsetrack.workout.weightText
import java.time.LocalDate
import java.time.Month
import java.time.ZoneId
import kotlin.math.max

private const val GESTURE_HINT =
    "Коснитесь точки для просмотра. Сведите или разведите пальцы для масштаба, " +
        "затем сдвигайте график. Для диапазона выберите две даты."

@Composable
internal fun Statistics(
    data: TrainingData,
    today: LocalDate,
    modifier: Modifier,
    pulse: @Composable () -> Unit,
) {
    var tab by rememberSaveable { mutableStateOf("plots") }
    val holder = rememberSaveableStateHolder()
    BoxWithConstraints(modifier.padding(horizontal = 12.dp), contentAlignment = Alignment.TopCenter) {
        val showTitle = maxHeight >= 400.dp
        val height = plotHeightDp(maxHeight.value, LocalDensity.current.fontScale).dp
        Column(Modifier.widthIn(max = if (tab == "plots") 1160.dp else 720.dp).fillMaxSize()) {
            if (showTitle) {
                Text(
                    "Статистика",
                    Modifier.padding(top = 12.dp),
                    style = MaterialTheme.typography.headlineLarge,
                )
            }
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(tab == "plots", { tab = "plots" }, { Text("Графики") }, Modifier.testTag("charts"))
                FilterChip(tab == "days", { tab = "days" }, { Text("Календарь") }, Modifier.testTag("calendar"))
                FilterChip(tab == "pulse", { tab = "pulse" }, { Text("Пульс") }, Modifier.testTag("pulse"))
            }
            holder.SaveableStateProvider(tab) {
                when (tab) {
                    "days" -> ActivityCalendar(data, Modifier.fillMaxSize())
                    "pulse" -> pulse()
                    else -> Trends(data, today, height)
                }
            }
        }
    }
}

@Composable
private fun Trends(
    data: TrainingData,
    today: LocalDate,
    height: Dp,
    model: AnalyticsViewModel = viewModel(),
) {
    var period by rememberSaveable { mutableStateOf(PeriodUnit.Month) }
    var offset by rememberSaveable { mutableIntStateOf(0) }
    var metric by rememberSaveable { mutableStateOf(Metric.Volume) }
    var compare by rememberSaveable { mutableStateOf(false) }
    var exercise by rememberSaveable { mutableStateOf("") }
    val zone = ZoneId.systemDefault()
    val first = period.move(period.first(today), offset)
    var attempt by remember { mutableIntStateOf(0) }
    val request =
        remember(data.history, zone, exercise, period, first, attempt) {
            AnalyticsRequest(data.history, zone, exercise, period, first)
        }
    DisposableEffect(model, request) {
        model.submit(request)
        onDispose { model.submit(null) }
    }
    val state by model.state.collectAsStateWithLifecycle()
    WorkoutColumns(Modifier.fillMaxSize(), spacing = 8.dp, topPadding = 0.dp, first = {
        PeriodPicker(request, offset, {
            period = it
            offset = 0
        }, { offset = it })
        ExercisePicker(data, exercise) { exercise = it }
        MetricPicker(metric) { metric = it }
    }) {
        TrendCard(state, request, metric, height, TrendActions(compare, { compare = it }, { attempt++ }))
        Hint(GESTURE_HINT)
    }
}

@Composable
private fun PeriodPicker(
    request: AnalyticsRequest,
    offset: Int,
    choose: (PeriodUnit) -> Unit,
    move: (Int) -> Unit,
) {
    val period = request.period
    val first = request.first
    val next = request.next
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        PeriodUnit.entries.forEach { unit ->
            FilterChip(
                period == unit,
                { choose(unit) },
                { Text(unit.label) },
                Modifier.testTag("period/$unit"),
            )
        }
    }
    PeriodHeader(
        "${first.format(shortDate)} — ${next.minusDays(1).format(shortDate)} ${next.minusDays(1).year}",
        offset,
        { move(offset - 1) },
        { move(offset + 1) },
        { move(0) },
    )
}

@Composable
private fun ExercisePicker(
    data: TrainingData,
    exercise: String,
    choose: (String) -> Unit,
) {
    Box {
        var menu by remember { mutableStateOf(false) }
        OutlinedButton({ menu = true }, Modifier.fillMaxWidth().testTag("chartExercise")) {
            Text((data.exercises.firstOrNull { it.id == exercise }?.name ?: "Все упражнения") + "  ▾")
        }
        DropdownMenu(menu, { menu = false }) {
            DropdownMenuItem({ Text("Все упражнения") }, {
                choose("")
                menu = false
            })
            data.exercises.forEach { item ->
                DropdownMenuItem({ Text(item.name) }, {
                    choose(item.id)
                    menu = false
                })
            }
        }
    }
}

@Composable
private fun MetricPicker(
    metric: Metric,
    choose: (Metric) -> Unit,
) {
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Metric.entries.forEach { option ->
            FilterChip(
                metric == option,
                { choose(option) },
                { Text(option.title) },
                Modifier.testTag("metric/$option"),
            )
        }
    }
}

private class TrendActions(
    val compare: Boolean,
    val change: (Boolean) -> Unit,
    val retry: () -> Unit,
)

@Composable
private fun TrendCard(
    state: AnalyticsState,
    request: AnalyticsRequest,
    metric: Metric,
    height: Dp,
    actions: TrendActions,
) {
    val first = request.first
    val compare = actions.compare
    Card(Modifier.fillMaxWidth(), colors = panelColors()) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) content@{
            Text(metric.title, style = MaterialTheme.typography.titleMedium)
            val result = state
            if (result is AnalyticsState.Failed && result.request === request) {
                AnalyticsError("Не удалось рассчитать статистику.", actions.retry)
                return@content
            }
            if (result !is AnalyticsState.Ready || result.request !== request) {
                LinearProgressIndicator(
                    Modifier.fillMaxWidth().semantics {
                        contentDescription = "Расчёт статистики"
                    },
                )
                return@content
            }
            val total = result.current.total
            val previous = result.previous
            Text(
                "${weightText(metric.value(total))} ${metric.unit}",
                style = MaterialTheme.typography.headlineLarge,
            )
            Comparison(result, metric, actions)
            key(first, request.period, metric, request.exercise, compare) {
                val current = result.current.series.getValue(metric)
                val priorSeries = if (compare) previous?.series?.get(metric).orEmpty() else emptyList()
                TrendPlot(first, current, priorSeries, metric, height)
            }
            if (total.sessions == 0) Hint("В этом периоде нет завершённых тренировок по выбранному фильтру.")
        }
    }
}

@Composable
private fun Comparison(
    result: AnalyticsState.Ready,
    metric: Metric,
    actions: TrendActions,
) {
    val previous = result.previous
    val prior = result.request.prior
    val first = result.request.first
    val total = result.current.total
    val compare = actions.compare
    if (previous == null) {
        AnalyticsError("Не удалось рассчитать предыдущий период.", actions.retry)
    } else {
        val before = previous.total
        Difference(metric.value(total), metric.value(before), metric.unit, "к предыдущему периоду")
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Сравнить периоды", Modifier.weight(1f))
            Switch(compare, actions.change, Modifier.testTag("compare"))
        }
        if (compare) {
            Text(
                "Пунктир  ·  ${prior.format(shortDate)} — ${first.minusDays(1).format(shortDate)}   " +
                    "${weightText(metric.value(before))} ${metric.unit}",
                color = MaterialTheme.colorScheme.secondary,
                style = MaterialTheme.typography.labelLarge,
            )
        }
    }
}

@Composable
private fun AnalyticsError(
    message: String,
    retry: () -> Unit,
) {
    Text(message, Modifier.semantics { liveRegion = LiveRegionMode.Polite }, color = MaterialTheme.colorScheme.error)
    TextButton(onClick = retry, modifier = Modifier.testTag("analyticsRetry")) { Text("Повторить") }
}
