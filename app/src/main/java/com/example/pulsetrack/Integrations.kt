package com.example.pulsetrack

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.pulsetrack.health.Availability
import com.example.pulsetrack.health.HealthState
import java.time.ZoneId

private const val DELETE_SOURCE_MESSAGE =
    "Будут удалены записи этого источника и связи с тренировками. " +
        "Тренировки PulseTrack и данные в Health Connect сохранятся."

@Composable
internal fun HealthCard(
    state: HealthState,
    open: () -> Unit,
) {
    Card(
        open,
        Modifier.fillMaxWidth().testTag("healthOpen"),
        colors =
            CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("Интеграции  →", style = MaterialTheme.typography.titleMedium)
            Text(state.source(), style = MaterialTheme.typography.labelLarge)
            val day = state.days.firstOrNull()
            if (day == null) {
                Text(
                    if (state.lastImport ==
                        null
                    ) {
                        state.status()
                    } else {
                        "Импортировано тренировок — ${state.sessions.size}"
                    },
                )
            } else {
                Text(day.date.format(dayFormat), style = MaterialTheme.typography.bodySmall)
                Totals(day.indicators, compact = true)
                if (day.indicators.pulse.isNotEmpty()) Text("Измерений пульса — ${day.indicators.pulse.size}")
            }
        }
    }
}

@Composable
internal fun Integrations(
    model: HealthModel,
    back: () -> Unit,
) {
    val state by model.state.collectAsStateWithLifecycle()
    var confirm by rememberSaveable(state.demo) { mutableStateOf(false) }
    var days by rememberSaveable(state.demo) { mutableStateOf(false) }
    val zone = ZoneId.systemDefault()
    Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
        Row(
            Modifier.widthIn(max = 720.dp).fillMaxWidth().padding(horizontal = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            TextButton(back) { Text("‹ Назад") }
            Text("Интеграции", style = MaterialTheme.typography.titleLarge)
        }
        LazyColumn(
            Modifier.widthIn(max = 720.dp).fillMaxSize().testTag("healthList"),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            item {
                ImportPanel(state, model) { confirm = true }
            }
            item {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        !days,
                        { days = false },
                        { Text("Тренировки · ${state.sessions.size}") },
                        Modifier.testTag("healthSessions"),
                    )
                    FilterChip(days, { days = true }, { Text("По дням") }, Modifier.testTag("healthDays"))
                }
                Note("Время телефона · ${zone.id}")
            }

            healthRecords(state, days, zone, model)
        }
    }
    if (confirm) ConfirmDelete(state, { confirm = false }) { model.clear() }
}

@Composable
private fun ImportPanel(
    state: HealthState,
    model: HealthModel,
    clear: () -> Unit,
) {
    Panel {
        Row(
            Modifier
                .fillMaxWidth()
                .testTag("healthDemo")
                .toggleable(
                    state.demo,
                    enabled = !state.busy,
                    role = Role.Switch,
                    onValueChange = { model.demo(it) },
                ),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("Деморежим", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
            Switch(state.demo, onCheckedChange = null, enabled = !state.busy)
        }
        HorizontalDivider()
        Text(state.source(), style = MaterialTheme.typography.titleMedium)
        if (state.demo) {
            Note("Примеры хранятся отдельно. Для загрузки нажмите «Импортировать».")
        } else {
            Permissions(state, model)
        }
        Button(
            { model.importNow() },
            Modifier.fillMaxWidth().testTag("healthImport"),
            enabled =
                !state.busy &&
                    (
                        state.demo ||
                            (
                                state.access?.availability == Availability.READY &&
                                    !state.access?.granted.isNullOrEmpty()
                            )
                    ),
        ) {
            Text("Импортировать за 30 дней")
        }
        if (state.busy) LinearProgressIndicator(Modifier.fillMaxWidth())
        state.message?.let { Text(it, Modifier.semantics { liveRegion = LiveRegionMode.Polite }) }
        Note("Последний импорт — " + (state.lastImport?.local()?.format(dateTimeFormat) ?: "ещё не было"))
        Diagnostics(state, clear)
    }
}

private fun LazyListScope.healthRecords(
    state: HealthState,
    days: Boolean,
    zone: ZoneId,
    model: HealthModel,
) {
    val empty = if (days) state.days.isEmpty() else state.sessions.isEmpty()
    if (empty) {
        item {
            Note(
                when {
                    state.lastImport == null -> "Здесь появятся данные после импорта."
                    days -> "За выбранный период нет показателей."
                    else -> "Нет импортированных тренировок. Проверьте доступ и записи в источнике."
                },
            )
        }
    } else if (days) {
        itemsIndexed(state.days, key = { _, day -> "day/${state.demo}/${day.date}" }) { index, day ->
            val start =
                day.date
                    .atStartOfDay(zone)
                    .toInstant()
                    .toEpochMilli()
            val end =
                day.date
                    .plusDays(1)
                    .atStartOfDay(zone)
                    .toInstant()
                    .toEpochMilli()
            Panel {
                Text(day.date.format(dayFormat), style = MaterialTheme.typography.titleMedium)
                Note(state.source())
                Totals(day.indicators)
                var show by rememberSaveable { mutableStateOf(index == 0) }
                if (day.indicators.pulse.isNotEmpty()) {
                    TextButton({ show = !show }) { Text(if (show) "Скрыть пульс" else "Показать пульс") }
                    if (show) PulseChart(day.indicators.pulse, start, end, "00:00" to "24:00")
                } else {
                    Note("Нет измерений пульса")
                }
            }
        }
    } else {
        itemsIndexed(state.sessions, key = {
            _,
            session,
            ->
            "session/${state.demo}/${session.record.id}"
        }) { index, session ->
            SessionPanel(state, session, index) { id -> model.link(session.record.id, id) }
        }
    }
}

@Composable
private fun ConfirmDelete(
    state: HealthState,
    dismiss: () -> Unit,
    clear: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = { dismiss() },
        title = { Text(if (state.demo) "Очистить демоданные?" else "Удалить импорт с телефона?") },
        text = {
            Text(
                DELETE_SOURCE_MESSAGE,
            )
        },
        confirmButton = {
            TextButton({
                dismiss()
                clear()
            }, enabled = !state.busy) { Text("Удалить") }
        },
        dismissButton = { TextButton({ dismiss() }) { Text("Отмена") } },
    )
}
