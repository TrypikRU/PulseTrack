package com.example.pulsetrack.workout.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

private const val MIN_COLUMN_DP = 320
private const val COLUMN_GAP_DP = 20
private const val PLOT_HEIGHT_FRACTION = .42f
private const val MIN_PLOT_DP = 136f
private const val MAX_PLOT_DP = 260f
private const val SCALED_PLOT_DP = 120f

// Width is the available content area after navigation, window insets and page padding.
internal fun fitsTwoColumns(
    widthDp: Float,
    fontScale: Float,
): Boolean = widthDp >= 2 * MIN_COLUMN_DP * fontScale.coerceAtLeast(1f) + COLUMN_GAP_DP

internal fun plotHeightDp(
    heightDp: Float,
    fontScale: Float,
): Float =
    (heightDp * PLOT_HEIGHT_FRACTION).coerceIn(MIN_PLOT_DP, MAX_PLOT_DP).coerceAtLeast(SCALED_PLOT_DP * fontScale)

@Composable
internal fun WorkoutColumns(
    modifier: Modifier,
    spacing: Dp = 14.dp,
    topPadding: Dp = 16.dp,
    first: @Composable ColumnScope.() -> Unit,
    second: @Composable ColumnScope.() -> Unit,
) {
    BoxWithConstraints(modifier, contentAlignment = Alignment.TopCenter) {
        val split = fitsTwoColumns(maxWidth.value.coerceAtMost(1160f), LocalDensity.current.fontScale)
        // Keep both groups at the same composition positions when the window is resized.
        FlowRow(
            Modifier
                .widthIn(max = if (split) 1160.dp else 640.dp)
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(top = topPadding, bottom = 16.dp),
            maxItemsInEachRow = if (split) 2 else 1,
            horizontalArrangement = Arrangement.spacedBy(20.dp),
            verticalArrangement = Arrangement.spacedBy(spacing),
        ) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(spacing), content = first)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(spacing), content = second)
        }
    }
}
