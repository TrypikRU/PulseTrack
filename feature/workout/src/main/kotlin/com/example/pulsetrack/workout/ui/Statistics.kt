package com.example.pulsetrack.workout.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.isSpecified
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.pulsetrack.charts.Viewport
import com.example.pulsetrack.charts.axisFor
import com.example.pulsetrack.charts.sampleIndices
import com.example.pulsetrack.workout.TrainingData
import com.example.pulsetrack.workout.weightText
import java.time.LocalDate
import java.time.Month
import java.time.ZoneId
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.round
import kotlin.math.roundToInt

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
    val next = request.next
    val prior = request.prior
    WorkoutColumns(Modifier.fillMaxSize(), spacing = 8.dp, topPadding = 0.dp, first = {
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            PeriodUnit.entries.forEach { unit ->
                FilterChip(
                    period == unit,
                    {
                        period = unit
                        offset = 0
                    },
                    { Text(unit.label) },
                    Modifier.testTag("period/$unit"),
                )
            }
        }
        PeriodHeader(
            "${first.format(shortDate)} — ${next.minusDays(1).format(shortDate)} ${next.minusDays(1).year}",
            offset,
            { offset-- },
            { offset++ },
            { offset = 0 },
        )
        Box {
            var menu by remember { mutableStateOf(false) }
            OutlinedButton({ menu = true }, Modifier.fillMaxWidth().testTag("chartExercise")) {
                Text((data.exercises.firstOrNull { it.id == exercise }?.name ?: "Все упражнения") + "  ▾")
            }
            DropdownMenu(menu, { menu = false }) {
                DropdownMenuItem({ Text("Все упражнения") }, {
                    exercise = ""
                    menu = false
                })
                data.exercises.forEach { item ->
                    DropdownMenuItem({ Text(item.name) }, {
                        exercise = item.id
                        menu = false
                    })
                }
            }
        }
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Metric.entries.forEach { option ->
                FilterChip(
                    metric == option,
                    { metric = option },
                    { Text(option.title) },
                    Modifier.testTag("metric/$option"),
                )
            }
        }
    }) {
        Card(Modifier.fillMaxWidth(), colors = panelColors()) {
            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) content@{
                Text(metric.title, style = MaterialTheme.typography.titleMedium)
                val result = state
                if (result is AnalyticsState.Failed && result.request === request) {
                    AnalyticsError("Не удалось рассчитать статистику.") { attempt++ }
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
                if (previous == null) {
                    AnalyticsError("Не удалось рассчитать предыдущий период.") { attempt++ }
                } else {
                    val before = previous.total
                    Difference(metric.value(total), metric.value(before), metric.unit, "к предыдущему периоду")
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("Сравнить периоды", Modifier.weight(1f))
                        Switch(compare, { compare = it }, Modifier.testTag("compare"))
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
                key(first, period, metric, exercise, compare) {
                    val current = result.current.series.getValue(metric)
                    val priorSeries = if (compare) previous?.series?.get(metric).orEmpty() else emptyList()
                    TrendPlot(first, current, priorSeries, metric, height)
                }
                if (total.sessions == 0) Hint("В этом периоде нет завершённых тренировок по выбранному фильтру.")
            }
        }
        Hint(
            GESTURE_HINT,
        )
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

@Composable
private fun TrendPlot(
    first: LocalDate,
    values: List<Double>,
    previous: List<Double>,
    metric: Metric,
    height: Dp,
) {
    val last = values.lastIndex
    var left by rememberSaveable { mutableDoubleStateOf(0.0) }
    var right by rememberSaveable { mutableDoubleStateOf(last.toDouble()) }
    val view = Viewport(left, right)
    var selected by rememberSaveable { mutableIntStateOf(-1) }
    var anchor by rememberSaveable { mutableIntStateOf(-1) }
    var interval by rememberSaveable { mutableStateOf(false) }
    val axis =
        remember(values, previous) {
            axisFor(
                max(values.max(), previous.maxOrNull() ?: 0.0).coerceAtLeast(1.0),
                metric == Metric.Reps || metric == Metric.Frequency,
            )
        }
    val colors = MaterialTheme.colorScheme
    val progress = reveal(values)
    val ticks = remember(axis) { (axis.divisions downTo 0).map(axis::label) }
    val gradient =
        remember(colors.primary) {
            Brush.verticalGradient(listOf(colors.primary.copy(alpha = .26f), Color.Transparent))
        }
    val line = remember { Path() }
    val fill = remember { Path() }
    val comparison = remember { Path() }
    val dash = remember { PathEffect.dashPathEffect(floatArrayOf(12f, 9f)) }
    val currentView = { Viewport(left, right) }
    val visible = floor(left).toInt()..ceil(right).toInt().coerceAtMost(last)
    val points = remember(values, visible) { sampleIndices(values, visible, 220) }
    val priorPoints =
        remember(previous, visible) {
            sampleIndices(previous, visible.first..min(previous.lastIndex, visible.last), 220)
        }

    fun transform(
        anchorX: Float,
        dx: Float,
        factor: Float,
        width: Float,
    ) {
        val updated = currentView().transform(anchorX, dx, factor, width, last)
        left = updated.start
        right = updated.end
    }

    fun label(index: Int) = first.plusDays(index.toLong()).format(shortDate)
    Row(Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
        Column(Modifier.height(height).padding(end = 4.dp), verticalArrangement = Arrangement.SpaceBetween) {
            for (tick in ticks) {
                Text(
                    tick,
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.onSurfaceVariant,
                )
            }
        }
        Column(Modifier.weight(1f)) {
            Canvas(
                Modifier
                    .fillMaxWidth()
                    .height(height)
                    .padding(vertical = 8.dp)
                    .testTag("trendPlot")
                    .semantics {
                        contentDescription =
                            "График: ${metric.title}, ${label(visible.first)} — ${label(visible.last)}"
                    }.pointerInput(interval) {
                        detectTapGestures { point ->
                            val index = currentView().nearest(point.x, size.width.toFloat())
                            if (interval && (anchor < 0 || selected != anchor)) anchor = index
                            selected = index
                        }
                    }.pointerInput(last) {
                        awaitEachGesture {
                            awaitFirstDown(requireUnconsumed = false)
                            var dx = 0f
                            var dy = 0f
                            var dragging = false
                            do {
                                val event = awaitPointerEvent()
                                if (event.changes.any { it.isConsumed }) break
                                val pan = event.calculatePan()
                                dx += pan.x
                                dy += pan.y
                                if (!dragging &&
                                    event.changes.size == 1 &&
                                    abs(dy) > viewConfiguration.touchSlop &&
                                    abs(dy) > abs(dx)
                                ) {
                                    break
                                }
                                if (event.changes.size > 1 || abs(dx) > viewConfiguration.touchSlop) dragging = true
                                if (dragging && event.changes.any { it.pressed }) {
                                    val center = event.calculateCentroid(useCurrent = false)
                                    if (center.isSpecified) {
                                        transform(
                                            center.x,
                                            pan.x,
                                            event.calculateZoom(),
                                            size.width.toFloat(),
                                        )
                                    }
                                    event.changes.forEach { it.consume() }
                                }
                            } while (event.changes.any { it.pressed })
                        }
                    },
            ) {
                val w = size.width
                val h = size.height
                val phase = progress.value

                fun x(i: Int) = view.x(i.toDouble(), w)

                fun y(value: Double) = axis.y(value * phase, h)
                for (line in 0..axis.divisions) {
                    val py = h * line / axis.divisions
                    drawLine(colors.outlineVariant.copy(alpha = .55f), Offset(0f, py), Offset(w, py), 1.dp.toPx())
                }
                clipRect(-3.dp.toPx(), -4.dp.toPx(), w + 3.dp.toPx(), h + 4.dp.toPx()) {
                    if (interval && anchor >= 0 && selected >= 0) {
                        drawRect(
                            colors.primary.copy(alpha = .12f),
                            Offset(min(x(anchor), x(selected)), 0f),
                            Size(abs(x(anchor) - x(selected)), h),
                        )
                    }

                    fun Path.trace(
                        data: List<Double>,
                        indices: List<Int>,
                    ) {
                        rewind()
                        indices.forEachIndexed { order, i ->
                            if (order == 0) moveTo(x(i), y(data[i])) else lineTo(x(i), y(data[i]))
                        }
                    }
                    line.trace(values, points)
                    fill.apply {
                        rewind()
                        addPath(line)
                        lineTo(x(points.last()), h)
                        lineTo(x(points.first()), h)
                        close()
                    }
                    drawPath(fill, gradient)
                    drawPath(line, colors.primary, style = Stroke(2.5.dp.toPx(), join = StrokeJoin.Round))
                    if (priorPoints.isNotEmpty()) {
                        comparison.trace(previous, priorPoints)
                        drawPath(comparison, colors.secondary, style = Stroke(2.dp.toPx(), pathEffect = dash))
                    }
                    if (right - left <=
                        15
                    ) {
                        for (i in points) drawCircle(colors.primary, 3.dp.toPx(), Offset(x(i), y(values[i])))
                    }
                    if (selected >= 0) {
                        drawLine(colors.primary, Offset(x(selected), 0f), Offset(x(selected), h), 1.dp.toPx())
                        drawCircle(colors.primary, 6.dp.toPx(), Offset(x(selected), y(values[selected])))
                        drawCircle(colors.surface, 3.dp.toPx(), Offset(x(selected), y(values[selected])))
                    }
                }
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                listOf(ceil(left).toInt(), ((left + right) / 2).roundToInt(), floor(right).toInt()).distinct().forEach {
                    Text(label(it), style = MaterialTheme.typography.labelSmall)
                }
            }
        }
    }
    if (selected >= 0) {
        val start = if (interval && anchor >= 0) min(anchor, selected) else selected
        val end = if (interval) max(anchor, selected) else selected
        val amount =
            remember(values, metric, start, end) {
                val detail = values.subList(start, end + 1)
                if (metric == Metric.Weight) detail.max() else detail.sum()
            }
        Surface(
            Modifier.fillMaxWidth().testTag("pointInfo"),
            color = colors.primaryContainer,
            shape = MaterialTheme.shapes.medium,
        ) {
            Text(
                label(start) + (if (end == start) "" else " — ${label(end)}") +
                    "    ·    ${weightText(round(amount * 100) / 100)} ${metric.unit}",
                Modifier.padding(12.dp),
                fontWeight = FontWeight.SemiBold,
            )
        }
    }
    FlowRow(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        itemVerticalAlignment = Alignment.CenterVertically,
    ) {
        FilterChip(
            interval,
            {
                interval = !interval
                anchor = -1
                selected = -1
            },
            { Text("Диапазон") },
            Modifier.testTag("interval"),
        )
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton({ transform(.5f, 0f, .5f, 1f) }, enabled = right - left < last) { Text("−") }
            TextButton(
                {
                    left = 0.0
                    right = last.toDouble()
                    selected = -1
                    anchor = -1
                },
                Modifier.testTag("resetZoom"),
            ) { Text("%.1f×".format(last / (right - left))) }
            IconButton(
                { transform(.5f, 0f, 2f, 1f) },
                Modifier.testTag("zoom"),
                enabled = right - left > 2,
            ) { Text("+") }
        }
    }
}
