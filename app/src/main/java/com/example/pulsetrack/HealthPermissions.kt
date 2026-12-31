package com.example.pulsetrack

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.Checkbox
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.unit.dp
import com.example.pulsetrack.health.AndroidHealthSource
import com.example.pulsetrack.health.Availability
import com.example.pulsetrack.health.HealthState
import com.example.pulsetrack.health.Metric

private fun Metric.label() =
    when (this) {
        Metric.SESSION -> "Тренировки"
        Metric.HEART -> "Пульс"
        Metric.STEPS -> "Шаги"
        Metric.ACTIVE -> "Активная энергия"
        Metric.TOTAL -> "Общая энергия"
    }

internal fun HealthState.status(): String {
    val access = access
    return when {
        demo -> "Демоисточник"
        access == null -> "Проверка Health Connect…"
        access.availability == Availability.UPDATE -> "Требуется обновить Health Connect"
        access.availability == Availability.UNAVAILABLE -> "Health Connect недоступен"
        access.granted.isEmpty() -> "Health Connect доступен · нет разрешений"
        else -> "Health Connect доступен · разрешено ${access.granted.size} из ${Metric.entries.size}"
    }
}

@Composable
internal fun Permissions(
    state: HealthState,
    model: HealthModel,
) {
    val context = LocalContext.current
    val access = state.access
    val ready = access?.availability == Availability.READY
    val granted = access?.granted.orEmpty()
    val missing = Metric.entries.toSet() - granted
    var selected by rememberSaveable { mutableStateOf(emptyList<String>()) }
    var expanded by rememberSaveable { mutableStateOf(false) }
    var issue by rememberSaveable { mutableStateOf<String?>(null) }
    val request =
        rememberLauncherForActivityResult(remember { AndroidHealthSource.contract() }) { result ->
            issue = if (result.isEmpty()) "Доступ не выдан. Разрешения можно изменить в настройках." else null
            selected = emptyList()
            model.refresh()
        }
    Text(state.status())
    if (ready) {
        TextButton({ expanded = !expanded }, Modifier.testTag("healthPermissions")) {
            Text(if (expanded) "Скрыть разрешения" else "Выбрать разрешения")
        }
        if (expanded) {
            PermissionList(granted, selected, state.busy) { selected = it }
            if (missing.isNotEmpty()) {
                val wanted = missing.filterTo(mutableSetOf()) { it.name in selected }
                OutlinedButton({
                    issue = null
                    try {
                        request.launch(AndroidHealthSource.permissions(wanted))
                    } catch (_: RuntimeException) {
                        issue = "Не удалось запросить доступ. Откройте настройки Health Connect."
                    }
                }, enabled = wanted.isNotEmpty() && !state.busy) { Text("Запросить выбранные") }
            }
        }
    }
    TextButton({
        issue = null
        try {
            context.startActivity(AndroidHealthSource.settings())
        } catch (_: RuntimeException) {
            issue = "Не удалось открыть Health Connect. Проверьте системные настройки Android."
        }
    }, enabled = !state.busy) { Text("Настройки Health Connect") }
    issue?.let { Text(it, color = MaterialTheme.colorScheme.error) }
}

@Composable
private fun PermissionList(
    granted: Set<Metric>,
    selected: List<String>,
    busy: Boolean,
    change: (List<String>) -> Unit,
) {
    Note("Разрешите чтение нужных данных. Проверьте, что Samsung Health передаёт их в Health Connect.")
    Metric.entries.forEach { metric ->
        val allowed = metric in granted
        val checked = allowed || metric.name in selected
        Row(
            Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .toggleable(checked, enabled = !allowed && !busy, role = Role.Checkbox) {
                    change(if (it) selected + metric.name else selected - metric.name)
                },
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Checkbox(checked, onCheckedChange = null, enabled = !allowed && !busy)
            Text(metric.label() + if (allowed) " · разрешено" else " · нет доступа")
        }
    }
}

@Composable
internal fun Diagnostics(
    state: HealthState,
    clear: () -> Unit,
) {
    var open by rememberSaveable(state.demo) { mutableStateOf(false) }
    TextButton({ open = !open }, Modifier.testTag("healthDiagnostics")) {
        Text(if (open) "Скрыть диагностику" else "Диагностика и очистка")
    }
    if (open) {
        Text("Сохранённые записи", style = MaterialTheme.typography.titleMedium)
        Metric.entries.forEach { metric ->
            val last = state.importedAt[metric]?.local()?.format(dateTimeFormat)
            val count =
                if (metric in
                    state.access?.granted.orEmpty()
                ) {
                    (state.counts[metric] ?: 0).toString()
                } else {
                    "нет доступа"
                }
            Note("${metric.label()} — $count" + (last?.let { " · $it" } ?: ""))
        }
        Note("Устройства в записях — " + state.devices.joinToString().ifBlank { "нет сведений" })
        if (!state.demo) Note("Текущее подключение часов через Health Connect определить нельзя.")
        OutlinedButton(
            clear,
            Modifier.testTag("healthClear"),
            enabled =
                !state.busy && (state.lastImport != null || state.counts.isNotEmpty()),
        ) {
            Text(if (state.demo) "Очистить демоданные" else "Очистить импорт")
        }
    }
}
