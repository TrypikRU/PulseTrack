package com.example.pulsetrack

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.TextButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.PointMode
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.example.pulsetrack.charts.Viewport
import com.example.pulsetrack.charts.axisFor
import com.example.pulsetrack.health.Pulse
import com.example.pulsetrack.health.HealthState
import java.time.ZoneId
import java.time.format.DateTimeFormatter

@Composable
internal fun PulseHistory(state: HealthState, open: () -> Unit) {
    val days = remember(state.days) { state.days.filter { it.indicators.pulse.isNotEmpty() } }
    val zone = ZoneId.systemDefault()
    LazyColumn(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item {
            Text(if (state.demo) "Демо · вымышленные данные" else "Samsung Health · Health Connect")
            if (days.isEmpty()) Text("Нет доступных измерений. Проверьте разрешения и выполните импорт.")
            TextButton(open) { Text("Интеграции  →") }
        }
        items(days, key = { it.date.toEpochDay() }) { day ->
            val samples = day.indicators.pulse
            Column(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(bottom = 16.dp)) {
                Text(day.date.format(DateTimeFormatter.ofPattern("d MMMM yyyy")), style = MaterialTheme.typography.titleLarge)
                PulseChart(samples, day.date.atStartOfDay(zone).toInstant().toEpochMilli(),
                    day.date.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli(), "00:00" to "24:00")
                Text("Распределение измерений", style = MaterialTheme.typography.titleMedium)
                Text("Расчёт по числу точек. Время в диапазоне не оценивается.", style = MaterialTheme.typography.bodySmall)
                val bands = remember(samples) { samples.groupingBy { it.bpm / 20 }.eachCount().toSortedMap() }
                for ((band, count) in bands) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("${band * 20}–${band * 20 + 19} уд/мин")
                        Text("$count из ${samples.size}")
                    }
                    LinearProgressIndicator(progress = { count.toFloat() / samples.size }, modifier = Modifier.fillMaxWidth())
                }
            }
        }
    }
}

/** Plot only reported samples. Missing periods stay blank, even at session boundaries. */
@Composable
internal fun PulseChart(samples: List<Pulse>, start: Long, end: Long, labels: Pair<String, String>) {
    if (samples.isEmpty() || end <= start) return
    val minimum = remember(samples) { samples.minOf { it.bpm } }
    val maximum = remember(samples) { samples.maxOf { it.bpm } }
    val horizontal = Viewport(start.toDouble(), end.toDouble())
    val vertical = axisFor(maximum.toDouble(), integer = true)
    val color = MaterialTheme.colorScheme.tertiary
    val grid = MaterialTheme.colorScheme.outlineVariant
    Text("Пульс  ·  $minimum–$maximum уд/мин", style = MaterialTheme.typography.titleMedium)
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Column(Modifier.height(128.dp), verticalArrangement = Arrangement.SpaceBetween) {
            Text(vertical.label(vertical.divisions), style = MaterialTheme.typography.labelSmall)
            Text("0", style = MaterialTheme.typography.labelSmall)
        }
        Column(Modifier.weight(1f)) {
            Spacer(Modifier.fillMaxWidth().height(128.dp).padding(vertical = 6.dp)
                .semantics { contentDescription = "Измерений пульса — ${samples.size}, с ${labels.first} до ${labels.second}" }
                .drawWithCache {
                    val points = samples.map {
                        Offset(horizontal.x(it.time.toDouble(), size.width), vertical.y(it.bpm.toDouble(), size.height))
                    }
                    onDrawBehind {
                        for (line in 0..vertical.divisions) {
                            val y = vertical.y(vertical.step * line, size.height)
                            drawLine(grid, Offset(0f, y), Offset(size.width, y), 1.dp.toPx())
                        }
                        drawPoints(points, PointMode.Points, color, 3.dp.toPx(), StrokeCap.Round)
                    }
                })
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(labels.first, style = MaterialTheme.typography.labelSmall)
                Text(labels.second, style = MaterialTheme.typography.labelSmall)
            }
        }
    }
    Text("Измерений — ${samples.size}. Пробелы означают, что в эти периоды нет показаний.",
        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
}
