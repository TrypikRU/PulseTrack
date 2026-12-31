package com.example.pulsetrack.workout.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LocalPinnableContainer
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.example.pulsetrack.workout.Lift
import com.example.pulsetrack.workout.Workout
import kotlinx.coroutines.delay
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.time.Duration.Companion.milliseconds

@Composable
internal fun ReorderArea(
    list: LazyListState,
    lifts: List<Lift>,
    names: Map<String, String>,
    onChange: ((Workout) -> Workout) -> Unit,
    content: @Composable (ExerciseDrag) -> Unit,
) {
    val change by rememberUpdatedState(onChange)
    val drag =
        remember(list) {
            ExerciseDrag(list) { from, to ->
                change { current ->
                    val items = current.lifts.toMutableList()
                    val start = items.indexOfFirst { it.id == from }
                    val end = items.indexOfFirst { it.id == to }
                    if (start < 0 || end < 0) {
                        current
                    } else {
                        items.add(end, items.removeAt(start))
                        current.copy(lifts = items)
                    }
                }
            }
        }
    val edge = with(LocalDensity.current) { 56.dp.toPx() }
    Box(
        Modifier.fillMaxSize().clipToBounds().onGloballyPositioned {
            drag.origin = it.positionInRoot().y
        },
    ) {
        content(drag)
        drag.source?.let { source ->
            LaunchedEffect(source, edge) {
                while (drag.source == source) {
                    withFrameNanos { }
                    val bottom = list.layoutInfo.viewportSize.height - edge
                    val speed =
                        when {
                            drag.y < edge -> drag.y - edge
                            drag.y > bottom -> drag.y - bottom
                            else -> 0f
                        }
                    if (speed != 0f) {
                        list.scrollBy(speed / 5)
                        drag.update(0f)
                    }
                }
            }
            Surface(
                modifier =
                    Modifier
                        .align(Alignment.TopCenter)
                        .offset { IntOffset(0, (drag.y - 24.dp.toPx()).roundToInt()) },
                shape = MaterialTheme.shapes.medium,
                shadowElevation = 6.dp,
                color = MaterialTheme.colorScheme.primary,
            ) {
                Text(
                    names[lifts.find { it.id == source }?.exerciseId] ?: "Упражнение",
                    Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                    maxLines = 1,
                )
            }
        }
    }
}

@Composable
internal fun DragHandle(
    drag: ExerciseDrag,
    id: String,
    index: Int,
    title: String,
) {
    val container = LocalPinnableContainer.current
    var top by remember { mutableFloatStateOf(0f) }
    Box(
        Modifier
            .size(48.dp)
            .testTag("dragExercise-$index")
            .semantics { contentDescription = "Перетащить упражнение $title" }
            .onGloballyPositioned { top = it.positionInRoot().y }
            .pointerInput(drag, id, container) {
                var pin: androidx.compose.ui.layout.PinnableContainer.PinnedHandle? = null

                fun finish(commit: Boolean) {
                    pin?.release()
                    pin = null
                    if (drag.source == id) drag.finish(commit)
                }
                try {
                    detectVerticalDragGestures(
                        onDragStart = {
                            pin = container?.pin()
                            drag.source = id
                            drag.target = id
                            drag.y = top - drag.origin + it.y
                        },
                        onDragEnd = { finish(true) },
                        onDragCancel = { finish(false) },
                    ) { _, delta -> drag.update(delta) }
                } finally {
                    finish(false)
                }
            },
        contentAlignment = Alignment.Center,
    ) { Text("☰", color = MaterialTheme.colorScheme.onSurfaceVariant) }
}

@Composable
internal fun SwipeSet(
    active: Boolean,
    done: Boolean,
    tag: String,
    toggle: () -> Unit,
    content: @Composable RowScope.() -> Unit,
) {
    var offset by remember { mutableFloatStateOf(0f) }
    val latestToggle by rememberUpdatedState(toggle)
    val translation by animateFloatAsState(offset, tween(if (offset == 0f) 160 else 0))
    Box(
        Modifier.fillMaxWidth().clipToBounds().testTag(tag).pointerInput(active) {
            if (!active) return@pointerInput
            val threshold = 64.dp.toPx()
            detectHorizontalDragGestures(
                onDragEnd = {
                    if (abs(offset) >= threshold) latestToggle()
                    offset = 0f
                },
                onDragCancel = { offset = 0f },
            ) { _, delta ->
                offset = (offset + delta).coerceIn(-2 * threshold, 2 * threshold)
            }
        },
    ) {
        if (abs(translation) > 40f) {
            Text(
                if (done) "↶" else "✓",
                Modifier.align(if (translation > 0) Alignment.CenterStart else Alignment.CenterEnd),
                color = MaterialTheme.colorScheme.primary,
            )
        }
        Row(
            Modifier.fillMaxWidth().graphicsLayer { translationX = translation },
            verticalAlignment = Alignment.CenterVertically,
            content = content,
        )
    }
}

@Composable
internal fun RestProgress(
    remaining: Long,
    seconds: Int,
    deadline: Long?,
) = key(deadline) {
    val total = remember { (seconds * 1000L).coerceAtLeast(remaining) }
    val progress by produceState(remaining / total.toFloat()) {
        while (value > 0f) {
            val left = (deadline ?: 0L) - System.currentTimeMillis()
            value = (left / total.toFloat()).coerceIn(0f, 1f)
            delay(50.milliseconds)
        }
    }
    val color = MaterialTheme.colorScheme.onSecondaryContainer
    Canvas(Modifier.padding(end = 10.dp).size(28.dp).testTag("restProgress")) {
        val stroke = Stroke(width = 3.dp.toPx(), cap = StrokeCap.Round)
        drawCircle(color.copy(alpha = 0.18f), style = stroke)
        drawArc(color, -90f, 360f * progress, useCenter = false, style = stroke)
    }
}
