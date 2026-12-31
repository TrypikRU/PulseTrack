package com.example.pulsetrack.workout.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import java.time.LocalDate

private const val LIGHT_LOAD_LIMIT = 5
private const val MODERATE_LOAD_LIMIT = 10
private const val HIGH_LOAD_INDEX = 3

private const val LIGHT_ALPHA = .22f
private const val MODERATE_ALPHA = .40f

internal fun loadScale(colors: androidx.compose.material3.ColorScheme) =
    listOf(
        colors.surfaceContainerHighest,
        lerp(colors.surface, colors.primary, LIGHT_ALPHA),
        lerp(colors.surface, colors.primary, MODERATE_ALPHA),
        colors.primary,
    )

internal fun level(count: Int) =
    when {
        count == 0 -> 0
        count <= LIGHT_LOAD_LIMIT -> 1
        count <= MODERATE_LOAD_LIMIT -> 2
        else -> HIGH_LOAD_INDEX
    }

@Composable
internal fun LoadLegend(scale: List<Color>) {
    FlowRow(
        Modifier.fillMaxWidth().padding(vertical = 8.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        itemVerticalAlignment = Alignment.CenterVertically,
    ) {
        Hint("Подходы")
        listOf("0", "1–5", "6–10", "11+").forEachIndexed { index, label ->
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                Spacer(Modifier.size(12.dp).background(scale[index], RoundedCornerShape(3.dp)))
                Hint(label)
            }
        }
    }
}

@Composable
internal fun YearHeatmap(
    year: Int,
    counts: Map<LocalDate, Int>,
    scale: List<Color>,
) {
    val first = LocalDate.of(year, 1, 1)
    val offset = first.dayOfWeek.value - 1
    val columns = (offset + first.lengthOfYear() + 6) / 7
    val levels =
        remember(year, counts) {
            IntArray(first.lengthOfYear()) { index -> level(counts[first.plusDays(index.toLong())] ?: 0) }
        }
    val active = remember(levels) { levels.count { it > 0 } }
    Card(Modifier.fillMaxWidth().testTag("calendarHeatmap")) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Активность за $year год", style = MaterialTheme.typography.titleMedium)
            Hint("Тренировочных дней: $active")
            Row {
                listOf("Янв", "Апр", "Июл", "Окт").forEach {
                    Text(it, Modifier.weight(1f), style = MaterialTheme.typography.labelSmall)
                }
            }
            Canvas(Modifier.fillMaxWidth().aspectRatio(columns / 7f)) {
                val step = size.width / columns
                val cell = Size(step * .82f, step * .82f)
                repeat(first.lengthOfYear()) { index ->
                    val slot = offset + index

                    drawRoundRect(
                        scale[levels[index]],
                        Offset(slot / 7 * step, slot % 7 * step),
                        cell,
                        CornerRadius(step * .2f),
                    )
                }
            }
        }
    }
}
