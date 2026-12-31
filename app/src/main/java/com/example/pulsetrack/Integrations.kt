package com.example.pulsetrack

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.pulsetrack.health.ActivityKind
import com.example.pulsetrack.health.AndroidHealthSource
import com.example.pulsetrack.health.Availability
import com.example.pulsetrack.health.Comparison
import com.example.pulsetrack.health.Confidence
import com.example.pulsetrack.health.HealthState
import com.example.pulsetrack.health.ImportedSession
import com.example.pulsetrack.health.Indicators
import com.example.pulsetrack.health.LocalSession
import com.example.pulsetrack.health.MIN_SESSION_OVERLAP_PERCENT
import com.example.pulsetrack.health.Metric
import com.example.pulsetrack.health.SESSION_TOLERANCE_MS
import com.example.pulsetrack.health.compareSession
import com.example.pulsetrack.workout.ui.dismissKeyboardOnTap
import com.example.pulsetrack.workout.ui.textInput
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import kotlin.math.abs
import kotlin.math.roundToLong

private const val MINUTES_PER_HOUR = 60

private const val MILLIS_PER_SECOND = 1000
private const val SECONDS_PER_MINUTE = 60
private const val SECONDS_PER_HOUR = 3600

private val dayFormat = DateTimeFormatter.ofPattern("dd.MM.yyyy")
private val timeFormat = DateTimeFormatter.ofPattern("HH:mm")
private val dateTimeFormat = DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm")

private fun Long.local() = Instant.ofEpochMilli(this).atZone(ZoneId.systemDefault())

private fun HealthState.source() = if (demo) "Демо · вымышленные данные" else "Samsung Health через Health Connect"

private fun Metric.label() =
    when (this) {
        Metric.SESSION -> "Тренировки"
        Metric.HEART -> "Пульс"
        Metric.STEPS -> "Шаги"
        Metric.ACTIVE -> "Активная энергия"
        Metric.TOTAL -> "Общая энергия"
    }

private fun HealthState.status(): String {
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

private const val DELETE_SOURCE_MESSAGE =
    "Будут удалены записи этого источника и связи с тренировками. " +
        "Тренировки PulseTrack и данные в Health Connect сохранятся."

@Composable
private fun Note(text: String) {
    Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
private fun Panel(content: @Composable ColumnScope.() -> Unit) {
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
                    Diagnostics(state) { confirm = true }
                }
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
    }
    if (confirm) {
        AlertDialog(
            onDismissRequest = { confirm = false },
            title = { Text(if (state.demo) "Очистить демоданные?" else "Удалить импорт с телефона?") },
            text = {
                Text(
                    DELETE_SOURCE_MESSAGE,
                )
            },
            confirmButton = {
                TextButton({
                    confirm = false
                    model.clear()
                }, enabled = !state.busy) { Text("Удалить") }
            },
            dismissButton = { TextButton({ confirm = false }) { Text("Отмена") } },
        )
    }
}

@Composable
private fun Permissions(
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
            Note("Разрешите чтение нужных данных. Проверьте, что Samsung Health передаёт их в Health Connect.")
            Metric.entries.forEach { metric ->
                val allowed = metric in granted
                val checked = allowed || metric.name in selected
                Row(
                    Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .toggleable(checked, enabled = !allowed && !state.busy, role = Role.Checkbox) {
                            selected = if (it) selected + metric.name else selected - metric.name
                        },
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Checkbox(checked, onCheckedChange = null, enabled = !allowed && !state.busy)
                    Text(metric.label() + if (allowed) " · разрешено" else " · нет доступа")
                }
            }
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
private fun Diagnostics(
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

private fun interval(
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
private fun Totals(
    data: Indicators,
    compact: Boolean = false,
) {
    val hasEnergy = data.activeKcal != null || data.totalKcal != null
    if (data.steps == null && !data.stepsEstimated && !hasEnergy) {
        if (!compact || data.pulse.isEmpty()) Text("Нет данных о шагах и энергозатратах")
    }
    if (data.stepsEstimated) {
        val amount = data.steps?.takeIf { it > 0 }?.toString() ?: "менее 1 шага"
        Text("Шаги — $amount · оценка пропорционально времени")
    } else {
        data.steps?.let { Text("Шаги — $it · по данным источника") }
    }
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

@Composable
private fun SessionPanel(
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
        val best = linked?.let { compareSession(record, it) } ?: session.suggestions.firstOrNull() ?: session.nearest
        if (!open && best != null) ConfidenceLabel(best)
        if (linked == null && session.suggestions.isEmpty()) {
            Note(session.noSuggestions(state.available.isEmpty()))
        }
        TextButton({ open = !open }, Modifier.testTag(if (index == 0) "healthDetails" else "healthDetails/$index")) {
            Text(if (open) "Свернуть" else "Подробнее")
        }
        if (open) {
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
            if (linked != null) {
                HorizontalDivider()
                LocalComparison(compareSession(record, linked))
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

private fun ActivityKind.label() =
    when (this) {
        ActivityKind.STRENGTH -> "силовая тренировка"
        ActivityKind.GENERAL -> "общая тренировка"
        ActivityKind.OTHER -> "другой вид активности"
        ActivityKind.UNKNOWN -> "неизвестен · повторите импорт для уточнения"
    }

private fun LocalSession.displayName() = name.ifBlank { "Без названия" }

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

@Composable
private fun ConfidenceLabel(match: Comparison) {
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
private fun LocalComparison(match: Comparison) {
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
private fun LinkOptions(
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
        val match = compareSession(record, local)
        AlertDialog(
            onDismissRequest = { selected = null },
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
                        selected = null
                        link(local.id)
                    },
                    Modifier.testTag("healthConfirmLink"),
                    enabled = !state.busy,
                ) { Text("Связать") }
            },
            dismissButton = {
                TextButton({ selected = null }, Modifier.testTag("healthCancelLink")) { Text("Отмена") }
            },
        )
    }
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
