package com.example.pulsetrack

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.pulsetrack.health.Comparison
import com.example.pulsetrack.health.Confidence
import com.example.pulsetrack.health.HealthState
import com.example.pulsetrack.health.ImportedSession
import com.example.pulsetrack.health.LocalSession
import com.example.pulsetrack.health.compareSession
import com.example.pulsetrack.workout.ui.dismissKeyboardOnTap
import com.example.pulsetrack.workout.ui.textInput
import java.time.ZoneId
import kotlin.math.abs

private const val MINUTES_PER_HOUR = 60

private const val MILLIS_PER_SECOND = 1000
private const val SECONDS_PER_MINUTE = 60
private const val SECONDS_PER_HOUR = 3600

@Composable
internal fun ConfidenceLabel(match: Comparison) {
    val level =
        when (match.confidence) {
            Confidence.HIGH -> "высокий"
            Confidence.MEDIUM -> "средний"
            Confidence.LOW -> "низкий"
        }
    Text(
        "Уровень совпадения · $level",
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.primary,
    )
}

private fun delta(ms: Long): String {
    if (ms == 0L) return "совпадает"
    val seconds = abs(ms) / MILLIS_PER_SECOND
    val minutes = seconds / SECONDS_PER_MINUTE % MINUTES_PER_HOUR
    val remainder = seconds % SECONDS_PER_MINUTE
    val time =
        when {
            seconds == 0L -> "менее чем на 1 с"
            seconds < SECONDS_PER_MINUTE -> "на $seconds с"
            seconds < SECONDS_PER_HOUR -> "на $minutes мин $remainder с"
            else -> "на ${seconds / SECONDS_PER_HOUR} ч $minutes мин $remainder с"
        }
    return if (ms < 0) "раньше $time" else "позже $time"
}

@Composable
internal fun LocalComparison(match: Comparison) {
    val local = match.local
    Text("PulseTrack · ${local.displayName()}", style = MaterialTheme.typography.titleMedium)
    Note(interval(local.start, local.end))
    ConfidenceLabel(match)
    Text("Начало ${delta(match.startDeltaMs)}\nКонец ${delta(match.endDeltaMs)}")
    Note(
        "Пересечение — ${match.overlapPercent}%\nРазница длительностей — ${match.durationDifferencePercent}%\n" +
            "Оба значения — от длительности более длинной тренировки.",
    )
}

@Composable
internal fun LinkOptions(
    state: HealthState,
    session: ImportedSession,
    link: (String?) -> Unit,
) {
    val record = session.record
    var choosing by remember(record) { mutableStateOf(false) }
    var selected by remember(record, state.available) { mutableStateOf<LocalSession?>(null) }
    if (session.suggestions.isEmpty()) {
        session.nearest?.let {
            Text("Ближайшая по времени", style = MaterialTheme.typography.labelLarge)
            LocalComparison(it)
        }
    } else {
        Text("Предложения PulseTrack", style = MaterialTheme.typography.titleMedium)
        session.suggestions.forEachIndexed { index, match ->
            LocalComparison(match)
            Button(
                { selected = match.local },
                Modifier.testTag(if (index == 0) "healthLink" else "healthLink/$index"),
                enabled = !state.busy,
            ) { Text("Сравнить и связать") }
        }
    }
    OutlinedButton({ choosing = true }, Modifier.testTag("healthManual"), enabled = !state.busy) {
        Text("Выбрать вручную")
    }
    if (choosing) {
        WorkoutPicker(state.available, dismiss = { choosing = false }) {
            choosing = false
            selected = it
        }
    }
    selected?.let { local ->
        LinkConfirmation(state, session, local, { selected = null }, link)
    }
}

@Composable
private fun LinkConfirmation(
    state: HealthState,
    session: ImportedSession,
    local: LocalSession,
    dismiss: () -> Unit,
    link: (String?) -> Unit,
) {
    val record = session.record
    val match = compareSession(record, local)
    AlertDialog(
        onDismissRequest = { dismiss() },
        title = { Text("Связать тренировки?") },
        text = {
            Column(
                Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(state.source(), style = MaterialTheme.typography.titleMedium)
                if (record.title.isNotBlank()) Text(record.title)
                Note("Тип активности · ${record.activity.label()}")
                Note(interval(record.start, record.end))
                HorizontalDivider()
                LocalComparison(match)
                if (!match.suggested) {
                    Text(
                        "Эта пара не соответствует условиям подбора. Проверьте тип активности и время.",
                        color = MaterialTheme.colorScheme.error,
                    )
                }
                Text("Обе исходные записи сохранятся. Связь можно отменить.")
            }
        },
        confirmButton = {
            Button(
                {
                    dismiss()
                    link(local.id)
                },
                Modifier.testTag("healthConfirmLink"),
                enabled = !state.busy,
            ) { Text("Связать") }
        },
        dismissButton = {
            TextButton({ dismiss() }, Modifier.testTag("healthCancelLink")) { Text("Отмена") }
        },
    )
}

@Composable
private fun WorkoutPicker(
    available: List<LocalSession>,
    dismiss: () -> Unit,
    choose: (LocalSession) -> Unit,
) {
    var query by remember { mutableStateOf("") }
    val results =
        remember(available, query, ZoneId.systemDefault()) {
            val filter = query.trim()
            if (filter.isEmpty()) {
                available
            } else {
                available.filter {
                    it.displayName().contains(filter, ignoreCase = true) ||
                        it.start
                            .local()
                            .format(dayFormat)
                            .contains(filter)
                }
            }
        }
    AlertDialog(
        onDismissRequest = dismiss,
        modifier = Modifier.dismissKeyboardOnTap(),
        title = { Text("Тренировки PulseTrack") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    query,
                    { query = it },
                    Modifier.fillMaxWidth().textInput(),
                    singleLine = true,
                    label = { Text("Название или дата") },
                    placeholder = { Text("дд.мм.гггг") },
                )
                if (results.isEmpty()) Note("Ничего не найдено. Измените запрос.")
                key(query) {
                    LazyColumn(Modifier.fillMaxWidth().weight(1f, fill = false).testTag("healthChoices")) {
                        items(results, key = { it.id }) { workout ->
                            Surface(
                                { choose(workout) },
                                Modifier.fillMaxWidth().testTag("healthChoose/${workout.id}"),
                                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                            ) {
                                Column(
                                    Modifier.padding(vertical = 12.dp),
                                    verticalArrangement = Arrangement.spacedBy(4.dp),
                                ) {
                                    Text(workout.displayName(), style = MaterialTheme.typography.titleSmall)
                                    Note(interval(workout.start, workout.end))
                                }
                            }
                            HorizontalDivider()
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(dismiss, Modifier.testTag("healthCancelLink")) { Text("Отмена") } },
    )
}
