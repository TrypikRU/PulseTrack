package com.example.pulsetrack

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.pulsetrack.health.HealthState
import com.example.pulsetrack.health.ImportedSession
import com.example.pulsetrack.health.Indicators
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlin.math.roundToLong

private const val MILLIS_PER_SECOND = 1000
private const val SECONDS_PER_MINUTE = 60
internal val dayFormat = DateTimeFormatter.ofPattern("dd.MM.yyyy")
internal val timeFormat = DateTimeFormatter.ofPattern("HH:mm")
internal val dateTimeFormat = DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm")

internal fun Long.local() = Instant.ofEpochMilli(this).atZone(ZoneId.systemDefault())

internal fun HealthState.source() = if (demo) "Демо · вымышленные данные" else "Samsung Health через Health Connect"

@Composable
internal fun Note(text: String) {
    Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
internal fun Panel(content: @Composable ColumnScope.() -> Unit) {
    Card(
        Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
    ) {
        Column(
            Modifier.fillMaxWidth().padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
            content = content,
        )
    }
}

internal fun interval(
    start: Long,
    end: Long,
): String {
    val from = start.local()
    val until = end.local()
    val endFormat = if (until.toLocalDate() == from.toLocalDate()) timeFormat else dateTimeFormat
    val length = (end - start) / MILLIS_PER_SECOND
    val range = "${from.format(dateTimeFormat)} – ${until.format(endFormat)}"
    return "$range  ·  ${length / SECONDS_PER_MINUTE} мин ${length % SECONDS_PER_MINUTE} с"
}

@Composable
internal fun Totals(
    data: Indicators,
    compact: Boolean = false,
) {
    val hasEnergy = data.activeKcal != null || data.totalKcal != null
    if (data.steps == null && !data.stepsEstimated && !hasEnergy) {
        if (!compact || data.pulse.isEmpty()) Text("Нет данных о шагах и энергозатратах")
    }
    StepCount(data)
    if (hasEnergy) {
        data.activeKcal?.let { Text("Активная энергия — ${it.kcal()}") }
        data.totalKcal?.let { Text("Общая энергия — ${it.kcal()}") }
        Note(
            if (data.energyEstimated) {
                "Для неполных интервалов PulseTrack рассчитал энергию пропорционально времени."
            } else {
                "Энергия — сумма записей источника за период."
            },
        )
    }
    if (data.backgroundPulseCount > 0) {
        Note("Включено фоновых измерений пульса — ${data.backgroundPulseCount} из ${data.pulse.size}.")
    }
}

@Composable
private fun StepCount(data: Indicators) {
    if (data.stepsEstimated) {
        val amount = data.steps?.takeIf { it > 0 }?.toString() ?: "менее 1 шага"
        Text("Шаги — $amount · оценка пропорционально времени")
    } else {
        data.steps?.let { Text("Шаги — $it · по данным источника") }
    }
}

private fun Double.kcal() = if (this > 0 && roundToLong() == 0L) "меньше 1 ккал" else "${roundToLong()} ккал"

@Composable
internal fun LinkedIndicators(
    session: ImportedSession,
    demo: Boolean,
    open: () -> Unit,
) {
    val record = session.record
    Card(open, Modifier.fillMaxWidth().padding(top = 12.dp).testTag("linkedHealth")) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                if (demo) "Связано · демоданные" else "Связано · Samsung Health",
                style = MaterialTheme.typography.titleMedium,
            )
            Note(interval(record.start, record.end))
            Totals(session.indicators)
            PulseChart(
                session.indicators.pulse,
                record.start,
                record.end,
                record.start.local().format(timeFormat) to record.end.local().format(timeFormat),
            )
            Text("Интеграции  →", color = MaterialTheme.colorScheme.primary)
        }
    }
}
