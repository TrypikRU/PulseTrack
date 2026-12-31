package com.example.pulsetrack

import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import com.example.pulsetrack.health.ActivityKind
import com.example.pulsetrack.health.HealthState
import com.example.pulsetrack.health.ImportedSession
import com.example.pulsetrack.health.LocalSession
import com.example.pulsetrack.health.MIN_SESSION_OVERLAP_PERCENT
import com.example.pulsetrack.health.SESSION_TOLERANCE_MS
import com.example.pulsetrack.health.compareSession
import java.time.Instant
import java.time.ZoneOffset
import kotlin.math.abs

@Composable
internal fun SessionPanel(
    state: HealthState,
    session: ImportedSession,
    index: Int,
    link: (String?) -> Unit,
) {
    val record = session.record
    val linked = session.linked
    var open by rememberSaveable { mutableStateOf(false) }
    Panel {
        Text(
            record.title.ifBlank { "Тренировка" },
            style = MaterialTheme.typography.titleMedium,
        )
        Note(state.source())
        Text(interval(record.start, record.end))
        Note("Тип активности · ${record.activity.label()}")
        if (linked != null) Text("Связано · ${linked.displayName()}")
        val best = remember(session) { session.bestComparison() }
        if (!open && best != null) ConfidenceLabel(best)
        if (linked == null && session.suggestions.isEmpty()) {
            Note(session.noSuggestions(state.available.isEmpty()))
        }
        TextButton({ open = !open }, Modifier.testTag(if (index == 0) "healthDetails" else "healthDetails/$index")) {
            Text(if (open) "Свернуть" else "Подробнее")
        }
        if (open) {
            SessionMeasurements(session)
            if (linked != null) {
                HorizontalDivider()
                LocalComparison(requireNotNull(best))
                OutlinedButton({ link(null) }, Modifier.testTag("healthUnlink"), enabled = !state.busy) {
                    Text("Отменить связь")
                }
            } else if (session.canLink && state.available.isNotEmpty()) {
                HorizontalDivider()
                LinkOptions(state, session, link)
            }
        }
    }
}

@Composable
private fun SessionMeasurements(session: ImportedSession) {
    val record = session.record
    record.device?.let { Note("Устройство · $it") }
    record.offsetSeconds?.let { offset ->
        if (record.start
                .local()
                .offset.totalSeconds != offset
        ) {
            val original = Instant.ofEpochMilli(record.start).atOffset(ZoneOffset.ofTotalSeconds(offset))
            Note("Начало в источнике · ${original.format(dateTimeFormat)} ${original.offset}")
        }
    }
    Totals(session.indicators)
    val samples = session.indicators.pulse
    if (samples.isEmpty()) {
        Note("Нет измерений пульса")
    } else {
        PulseChart(
            samples,
            record.start,
            record.end,
            record.start.local().format(timeFormat) to record.end.local().format(timeFormat),
        )
    }
}

internal fun ActivityKind.label() =
    when (this) {
        ActivityKind.STRENGTH -> "силовая тренировка"
        ActivityKind.GENERAL -> "общая тренировка"
        ActivityKind.OTHER -> "другой вид активности"
        ActivityKind.UNKNOWN -> "неизвестен · повторите импорт для уточнения"
    }

internal fun LocalSession.displayName() = name.ifBlank { "Без названия" }

private fun ImportedSession.noSuggestions(noWorkouts: Boolean) =
    when {
        !canLink -> "Связь недоступна. Проверьте источник и время тренировки."
        noWorkouts -> "Нет свободных завершённых тренировок PulseTrack с указанным временем."
        record.activity == ActivityKind.UNKNOWN -> "Тип неизвестен. Выберите тренировку вручную или повторите импорт."
        record.activity == ActivityKind.OTHER -> "Для этого вида активности доступен только ручной выбор."
        else ->
            "Нет совпадений по времени. " +
                buildList {
                    nearest?.let {
                        if (abs(it.startDeltaMs) > SESSION_TOLERANCE_MS) add("Начало отличается более чем на 5 минут.")
                        if (abs(it.endDeltaMs) > SESSION_TOLERANCE_MS) add("Конец отличается более чем на 5 минут.")
                        if (it.overlapPercent <
                            MIN_SESSION_OVERLAP_PERCENT
                        ) {
                            add("Пересечение меньше $MIN_SESSION_OVERLAP_PERCENT% более длинной тренировки.")
                        }
                    }
                }.joinToString(" ")
    }

private fun ImportedSession.bestComparison() =
    linked?.let { compareSession(record, it) } ?: suggestions.firstOrNull() ?: nearest
