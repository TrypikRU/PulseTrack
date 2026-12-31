package com.example.pulsetrack.workout.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.FilterChip
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableDoubleState
import androidx.compose.runtime.MutableIntState
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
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
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.pulsetrack.charts.Axis
import com.example.pulsetrack.charts.Viewport
import com.example.pulsetrack.charts.axisFor
import com.example.pulsetrack.charts.sampleIndices
import com.example.pulsetrack.workout.weightText
import java.time.LocalDate
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.round
import kotlin.math.roundToInt

private class PlotState(
    val last: Int,
    bounds: Pair<MutableDoubleState, MutableDoubleState>,
    selection: MutableIntState,
    anchorState: MutableIntState,
    range: MutableState<Boolean>,
) {
    var left by bounds.first
    var right by bounds.second
    var selected by selection
    var anchor by anchorState
    var interval by range
    val view get() = Viewport(left, right)
    val hasInterval get() = interval && anchor >= 0 && selected >= 0
    val visible by derivedStateOf { floor(left).toInt()..ceil(right).toInt().coerceAtMost(last) }

    fun select(index: Int) {
        if (interval && (anchor < 0 || selected != anchor)) anchor = index
        selected = index
    }

    fun transform(
        anchorX: Float,
        dx: Float,
        factor: Float,
        width: Float,
    ) {
        val updated = view.transform(anchorX, dx, factor, width, last)
        left = updated.start
        right = updated.end
    }
}

@Composable
private fun rememberPlotState(last: Int): PlotState {
    val left = rememberSaveable { mutableDoubleStateOf(0.0) }
    val right = rememberSaveable { mutableDoubleStateOf(last.toDouble()) }

    val selected = rememberSaveable { mutableIntStateOf(-1) }
    val anchor = rememberSaveable { mutableIntStateOf(-1) }
    val interval = rememberSaveable { mutableStateOf(false) }

    return remember(last) { PlotState(last, left to right, selected, anchor, interval) }
}

@Composable
internal fun TrendPlot(
    first: LocalDate,
    values: List<Double>,
    previous: List<Double>,
    metric: Metric,
    height: Dp,
) {
    val last = values.lastIndex

    val state = rememberPlotState(last)
    val axis =
        remember(values, previous) {
            axisFor(
                max(values.max(), previous.maxOrNull() ?: 0.0).coerceAtLeast(1.0),
                metric == Metric.Reps || metric == Metric.Frequency,
            )
        }
    val colors = MaterialTheme.colorScheme

    val ticks = remember(axis) { (axis.divisions downTo 0).map(axis::label) }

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
            val visible = state.visible
            PlotCanvas(
                Modifier
                    .fillMaxWidth()
                    .height(height)
                    .padding(vertical = 8.dp)
                    .testTag("trendPlot")
                    .semantics {
                        contentDescription =
                            "График: ${metric.title}, ${label(visible.first)} — ${label(visible.last)}"
                    }.pointerInput(state) {
                        detectTapGestures { point ->
                            state.select(state.view.nearest(point.x, size.width.toFloat()))
                        }
                    }.pointerInput(state) { panPlot(state) },
                state,
                axis,
                values,
                previous,
            )
            PlotLabels(state, ::label)
        }
    }
    PointDetails(state, values, metric, ::label)
    PlotControls(state)
}

@Composable
private fun PlotLabels(
    state: PlotState,
    label: (Int) -> String,
) {
    val left = state.left
    val right = state.right
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        listOf(ceil(left).toInt(), ((left + right) / 2).roundToInt(), floor(right).toInt()).distinct().forEach {
            Text(label(it), style = MaterialTheme.typography.labelSmall)
        }
    }
}

@Composable
private fun PointDetails(
    state: PlotState,
    values: List<Double>,
    metric: Metric,
    label: (Int) -> String,
) {
    val colors = MaterialTheme.colorScheme
    val selected = state.selected
    val interval = state.interval
    val anchor = state.anchor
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
}

@Composable
private fun PlotControls(state: PlotState) {
    with(state) {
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
}

private suspend fun PointerInputScope.panPlot(state: PlotState) {
    awaitEachGesture {
        awaitFirstDown(requireUnconsumed = false)
        var dx = 0f
        var dy = 0f
        var dragging = false
        do {
            val event = awaitPointerEvent()
            if (event.changes.any { it.isConsumed }) return@awaitEachGesture
            val pan = event.calculatePan()
            dx += pan.x
            dy += pan.y

            val vertical = abs(dy) > viewConfiguration.touchSlop && abs(dy) > abs(dx)
            if (!dragging && event.changes.size == 1 && vertical) return@awaitEachGesture
            if (event.changes.size > 1 || abs(dx) > viewConfiguration.touchSlop) dragging = true
            if (dragging && event.changes.any { it.pressed }) {
                val center = event.calculateCentroid(useCurrent = false)
                if (center.isSpecified) {
                    state.transform(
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
}

@Composable
private fun PlotCanvas(
    modifier: Modifier,
    state: PlotState,
    axis: Axis,
    values: List<Double>,
    previous: List<Double>,
) {
    val colors = MaterialTheme.colorScheme
    val progress = reveal(values)

    val renderer = remember(colors, axis) { PlotRenderer(colors, axis) }

    val visible = state.visible
    val points = remember(values, visible) { sampleIndices(values, visible, 220) }
    val priorPoints =
        remember(previous, visible) {
            sampleIndices(previous, visible.first..min(previous.lastIndex, visible.last), 220)
        }

    val series = remember(values, previous, points, priorPoints) { PlotSeries(values, previous, points, priorPoints) }
    Canvas(modifier) {
        renderer.draw(this, state, series, progress.value)
    }
}

private class PlotSeries(
    val values: List<Double>,
    val previous: List<Double>,
    val points: List<Int>,
    val priorPoints: List<Int>,
)

private const val POINT_SPAN = 15

private class PlotRenderer(
    val colors: ColorScheme,
    val axis: Axis,
) {
    private val gradient = Brush.verticalGradient(listOf(colors.primary.copy(alpha = .26f), Color.Transparent))
    private val line = Path()
    private val fill = Path()
    private val comparison = Path()
    private val dash = PathEffect.dashPathEffect(floatArrayOf(12f, 9f))

    fun draw(
        scope: DrawScope,
        state: PlotState,
        series: PlotSeries,
        phase: Float,
    ) = with(scope) {
        val values = series.values
        val points = series.points
        val priorPoints = series.priorPoints
        val previous = series.previous
        val view = state.view
        val selected = state.selected
        val anchor = state.anchor
        val w = size.width
        val h = size.height

        fun x(i: Int) = view.x(i.toDouble(), w)

        fun y(value: Double) = axis.y(value * phase, h)
        for (line in 0..axis.divisions) {
            val py = h * line / axis.divisions
            drawLine(colors.outlineVariant.copy(alpha = .55f), Offset(0f, py), Offset(w, py), 1.dp.toPx())
        }
        clipRect(-3.dp.toPx(), -4.dp.toPx(), w + 3.dp.toPx(), h + 4.dp.toPx()) {
            if (state.hasInterval) {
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

            if (view.end - view.start <= POINT_SPAN) {
                for (i in points) drawCircle(colors.primary, 3.dp.toPx(), Offset(x(i), y(values[i])))
            }
            if (selected >= 0) {
                drawLine(colors.primary, Offset(x(selected), 0f), Offset(x(selected), h), 1.dp.toPx())
                drawCircle(colors.primary, 6.dp.toPx(), Offset(x(selected), y(values[selected])))
                drawCircle(colors.surface, 3.dp.toPx(), Offset(x(selected), y(values[selected])))
            }
        }
    }
}
