package com.example.pulsetrack.workout.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.pulsetrack.workout.TrainingData
import com.example.pulsetrack.workout.completedSets
import com.example.pulsetrack.workout.durationText
import com.example.pulsetrack.workout.totalSets
import com.example.pulsetrack.workout.volumeHundredths
import com.example.pulsetrack.workout.volumeKg
import com.example.pulsetrack.workout.weightText
import kotlinx.coroutines.delay
import java.time.LocalDate
import java.time.ZoneId
import kotlin.math.roundToInt
import kotlin.time.Duration.Companion.minutes

@Composable
fun TrainingOverview(
    data: TrainingData,
    statistics: Boolean,
    modifier: Modifier,
    health: @Composable () -> Unit,
    pulse: @Composable () -> Unit,
    open: () -> Unit,
) {
    val today by produceState(LocalDate.now()) {
        while (true) {
            value = LocalDate.now()
            delay(1.minutes)
        }
    }
    Box(modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        val area = Modifier.widthIn(max = 1200.dp).fillMaxSize()
        if (statistics) {
            Statistics(data, today, area, pulse)
        } else {
            Dashboard(data, today, area, health, open)
        }
    }
}

@Composable
private fun Dashboard(
    data: TrainingData,
    today: LocalDate,
    modifier: Modifier,
    health: @Composable () -> Unit,
    open: () -> Unit,
) {
    val user = profile()
    val zone = ZoneId.systemDefault()
    val days = remember(data.history, zone) { dailyTotals(data.history, zone) }
    val monday = today.monday()
    var offset by rememberSaveable { mutableIntStateOf(0) }
    val start = monday.plusWeeks(offset.toLong())
    val week = remember(days, start) { days.series(start, start.plusWeeks(1)) }
    val sum = remember(week) { week.total() }
    val before = remember(days, start) { days.series(start.minusWeeks(1), start).total() }
    var chosen by rememberSaveable(start) { mutableIntStateOf(if (offset == 0) today.dayOfWeek.value - 1 else 0) }
    val best = remember(data.history) { data.history.maxByOrNull { it.volumeHundredths } }
    val total = remember(days) { days.values.toList().total() }
    WorkoutColumns(modifier.padding(horizontal = 12.dp), first = {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("PulseTrack", color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold)
                Text(
                    if (user.name.isBlank()) "Обзор" else "Привет, ${user.name}!",
                    style = MaterialTheme.typography.headlineLarge,
                )
            }
            Box(
                Modifier.size(44.dp).background(MaterialTheme.colorScheme.secondaryContainer, CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    user.name
                        .take(1)
                        .uppercase()
                        .ifEmpty { "PT" },
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                )
            }
        }
        data.current?.let {
            Card(
                open,
                Modifier.fillMaxWidth(),
                colors =
                    CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer),
            ) {
                Column(Modifier.padding(16.dp)) {
                    Text(if (it.startedAt == null) "План тренировки" else "Сейчас на тренировке")
                    Text(it.name.ifBlank { "Без названия" }, style = MaterialTheme.typography.titleLarge)
                    Text("${it.completedSets} из ${it.totalSets} подх.   ·   Продолжить  →")
                }
            }
        }
        PeriodHeader(
            "${shortDate.format(start)} — ${shortDate.format(start.plusDays(6))}",
            offset,
            { offset-- },
            { offset++ },
            { offset = 0 },
        )
        Rings(sum, user)
    }) {
        Card(Modifier.fillMaxWidth(), colors = panelColors()) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Объём за неделю", style = MaterialTheme.typography.titleMedium)
                Text("${weightText(sum.kg)} кг", style = MaterialTheme.typography.headlineLarge)
                Difference(sum.kg, before.kg, "кг", "к прошлой неделе")
                WeeklyBars(week, chosen) { chosen = it }
                HorizontalDivider()
                AnimatedContent(chosen, label = "День недели") { index ->
                    val day = week[index]
                    Column {
                        Text(shortDate.format(start.plusDays(index.toLong())), fontWeight = FontWeight.Bold)
                        Hint(
                            if (day.sessions == 0) {
                                "Нет завершённых тренировок"
                            } else {
                                "${day.sessions} трен.   ·   ${day.sets} подх.   ·   ${weightText(day.kg)} кг"
                            },
                        )
                    }
                }
            }
        }
        if (data.current == null) Button(open, Modifier.fillMaxWidth()) { Text("К тренировкам  →") }
        health()
        if (best != null) {
            Expandable("Лучший объём за тренировку", "${weightText(best.volumeKg)} кг", "record") {
                Text(best.name, fontWeight = FontWeight.Bold)
                Hint("${date(requireNotNull(best.startedAt))}  ·  ${best.completedSets} подх.")
            }
            Expandable("За всё время", "${total.sessions} трен.", "lifetime") {
                Text("${weightText(total.kg)} кг   ·   ${total.sets} подх.   ·   ${total.reps} повт.")
                Hint("Время тренировок: ${durationText(total.seconds)}")
            }
            Heading("Последняя тренировка")
            SessionCard(data.history.first(), open)
        }
    }
}

@Composable
internal fun panelColors() = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)

@Composable
internal fun PeriodHeader(
    text: String,
    offset: Int,
    previous: () -> Unit,
    next: () -> Unit,
    reset: () -> Unit,
) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        IconButton(
            previous,
            Modifier.testTag("previousPeriod").semantics { contentDescription = "Предыдущий период" },
        ) {
            Text("‹", style = MaterialTheme.typography.headlineLarge)
        }
        TextButton(reset, Modifier.weight(1f).testTag("resetPeriod")) {
            Text(text, style = MaterialTheme.typography.titleMedium)
        }
        IconButton(
            next,
            Modifier.testTag("nextPeriod").semantics { contentDescription = "Следующий период" },
            enabled = offset < 0,
        ) { Text("›", style = MaterialTheme.typography.headlineLarge) }
    }
}

@Composable
internal fun Difference(
    value: Double,
    previous: Double,
    unit: String,
    label: String,
) {
    val delta = value - previous
    val change =
        if (previous > 0) {
            val percent = (delta * 100 / previous).roundToInt()
            (if (percent > 0) "+" else "") + "$percent%  ·  $label"
        } else {
            "Предыдущий период: 0 $unit"
        }
    Text(
        change,
        style = MaterialTheme.typography.labelLarge,
        color = if (delta > 0) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

@Composable
private fun Expandable(
    title: String,
    value: String,
    tag: String,
    content: @Composable ColumnScope.() -> Unit,
) {
    var expanded by rememberSaveable { mutableStateOf(false) }
    Card({ expanded = !expanded }, Modifier.fillMaxWidth().testTag(tag), colors = panelColors()) {
        Column(Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(title, Modifier.weight(1f))
                Text("$value   " + if (expanded) "−" else "+", fontWeight = FontWeight.Bold)
            }
            AnimatedVisibility(expanded) {
                Column(
                    Modifier.padding(top = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                    content = content,
                )
            }
        }
    }
}

@Composable
internal fun reveal(key: Any): State<Float> {
    val progress = remember { Animatable(0f) }
    LaunchedEffect(key) {
        progress.snapTo(0f)
        progress.animateTo(1f, tween(550, easing = FastOutSlowInEasing))
    }
    return progress.asState()
}

@Composable
private fun Rings(
    sum: Totals,
    goals: Profile,
) {
    val colors = listOf(Color(0xFF81A7FF), Color(0xFF50E2C2), Color(0xFFFFAB69))
    val values = listOf(sum.sessions.toDouble(), sum.seconds / 60.0, sum.kg)
    val limits = listOf(goals.workouts, goals.minutes, goals.kg)
    val labels = listOf("Тренировки", "Минуты", "Объём, кг")
    val phase = reveal(sum)
    val ratios = values.mapIndexed { i, v -> (v / limits[i]).toFloat().coerceIn(0f, 1f) }
    Surface(shape = RoundedCornerShape(24.dp), color = Color(0xFF142343), contentColor = Color.White) {
        Row(
            Modifier.fillMaxWidth().padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Box(Modifier.weight(1f).aspectRatio(1f).testTag("rings"), contentAlignment = Alignment.Center) {
                Canvas(Modifier.fillMaxSize()) {
                    val stroke = size.minDimension * 0.069f
                    colors.forEachIndexed { index, color ->
                        val inset = stroke * (0.6f + 1.35f * index)
                        val d = size.minDimension - 2 * inset
                        val style = Stroke(stroke, cap = StrokeCap.Round)
                        drawCircle(color.copy(alpha = .16f), d / 2, style = style)
                        if (ratios[index] > 0) {
                            drawArc(
                                color,
                                -90f,
                                ratios[index] * 360f * phase.value,
                                false,
                                Offset(inset, inset),
                                Size(d, d),
                                style = style,
                            )
                        }
                    }
                }
                Text("${(ratios.average() * 100).roundToInt()}%", style = MaterialTheme.typography.labelLarge)
            }
            Column(Modifier.weight(1.15f), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                labels.forEachIndexed { index, label ->
                    Column {
                        Text(label, color = colors[index], style = MaterialTheme.typography.labelMedium)
                        val value = if (index == 1) (sum.seconds / 60).toString() else weightText(values[index])
                        Text("$value / ${limits[index]}", fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
    }
}

@Composable
private fun WeeklyBars(
    week: List<Totals>,
    selected: Int,
    choose: (Int) -> Unit,
) {
    val phase = reveal(week)
    val max = week.maxOf { it.kg }.coerceAtLeast(1.0)
    val primary = MaterialTheme.colorScheme.primary
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
        listOf("Пн", "Вт", "Ср", "Чт", "Пт", "Сб", "Вс").forEachIndexed { i, label ->
            Surface(
                onClick = { choose(i) },
                modifier =
                    Modifier
                        .weight(1f)
                        .testTag("weekday-$i")
                        .semantics { contentDescription = "$label, ${weightText(week[i].kg)} кг" },
                shape = RoundedCornerShape(12.dp),
                color = if (selected == i) primary.copy(alpha = .09f) else Color.Transparent,
            ) {
                Column(Modifier.padding(vertical = 8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Canvas(Modifier.width(17.dp).height(95.dp)) {
                        drawRoundRect(primary.copy(alpha = .08f), cornerRadius = CornerRadius(size.width / 2))
                        val h = size.height * (week[i].kg / max).toFloat() * phase.value
                        if (h > 0) {
                            drawRoundRect(
                                primary.copy(alpha = if (selected == i) 1f else .55f),
                                Offset(0f, size.height - h),
                                Size(size.width, h),
                                CornerRadius(size.width / 2),
                            )
                        }
                    }
                    Text(
                        label,
                        Modifier.padding(top = 6.dp),
                        color =
                            if (i == selected) {
                                primary
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                    )
                }
            }
        }
    }
}
