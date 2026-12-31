package com.example.pulsetrack.workout.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.example.pulsetrack.workout.Exercise
import com.example.pulsetrack.workout.TrainingData
import com.example.pulsetrack.workout.Workout
import com.example.pulsetrack.workout.completedSets
import com.example.pulsetrack.workout.weightText
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

private val russian = Locale.forLanguageTag("ru")
private val monthTitle = DateTimeFormatter.ofPattern("LLLL yyyy", russian)
private val dayTitle = DateTimeFormatter.ofPattern("d MMMM yyyy", russian)
private val weekdays = listOf("Пн", "Вт", "Ср", "Чт", "Пт", "Сб", "Вс")
private const val ORIGIN = 100_000

@Composable
internal fun ActivityCalendar(
    data: TrainingData,
    modifier: Modifier = Modifier,
) {
    val zone = ZoneId.systemDefault()
    val today = LocalDate.now(zone)
    val mode = rememberSaveable { mutableStateOf(false) }
    val weekly by mode
    var selectedEpoch by rememberSaveable { mutableLongStateOf(today.toEpochDay()) }
    val selectedDay = LocalDate.ofEpochDay(selectedEpoch)
    var reset by rememberSaveable { mutableIntStateOf(0) }
    var muscle by rememberSaveable { mutableStateOf<String?>(null) }
    val exercises = remember(data.exercises) { data.exercises.associateBy { it.id } }
    val groups =
        remember(exercises) {
            exercises.values
                .map { it.muscle }
                .distinct()
                .sorted()
        }
    val calendar =
        remember(data.history, exercises, muscle, zone) { calendarData(data.history, exercises, muscle, zone) }
    val history = calendar.history
    val counts = calendar.counts
    val colors = MaterialTheme.colorScheme
    val scale = remember(colors) { loadScale(colors) }
    LazyColumn(
        modifier.fillMaxSize(),
        contentPadding = PaddingValues(vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            CalendarFilters(
                mode,
                groups,
                muscle,
                { muscle = it },
            ) {
                selectedEpoch = today.toEpochDay()
                reset++
            }
        }
        item {
            key(weekly, reset) {
                CalendarPeriods(CalendarPage(weekly, selectedDay, today, counts, scale)) {
                    selectedEpoch = it.toEpochDay()
                }
            }
            LoadLegend(scale)
        }

        item { DayHeading(selectedDay, selectedDay in history, data.history.isEmpty(), muscle) }
        items(history[selectedDay].orEmpty(), key = { it.id }) { workout ->

            CalendarWorkout(workout, exercises)
        }
        item { YearHeatmap(selectedDay.year, counts, scale) }
    }
}

private class CalendarData(
    val history: Map<LocalDate, List<Workout>>,
    val counts: Map<LocalDate, Int>,
)

private fun calendarData(
    sessions: List<Workout>,
    exercises: Map<String, Exercise>,
    muscle: String?,
    zone: ZoneId,
): CalendarData {
    val history = mutableMapOf<LocalDate, MutableList<Workout>>()
    val counts = mutableMapOf<LocalDate, Int>()
    for (workout in sessions) {
        val start = workout.startedAt ?: continue
        val filtered =
            if (muscle == null) {
                workout
            } else {
                workout.copy(
                    lifts = workout.lifts.filter { exercises[it.exerciseId]?.muscle == muscle },
                )
            }

        val count = filtered.completedSets
        if (count > 0) {
            val day = Instant.ofEpochMilli(start).atZone(zone).toLocalDate()
            history.getOrPut(day) { mutableListOf() }.add(filtered)
            counts[day] = counts.getOrDefault(day, 0) + count
        }
    }
    return CalendarData(history, counts)
}

@Composable
private fun CalendarFilters(
    mode: MutableState<Boolean>,
    groups: List<String>,
    muscle: String?,
    filter: (String?) -> Unit,
    today: () -> Unit,
) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        FilterChip(!mode.value, { mode.value = false }, { Text("Месяц") }, Modifier.testTag("calendarMonth"))
        FilterChip(mode.value, { mode.value = true }, { Text("Неделя") }, Modifier.testTag("calendarWeek"))
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.weight(1f)) {
            var expanded by remember { mutableStateOf(false) }
            OutlinedButton({ expanded = true }, Modifier.testTag("calendarFilter")) {
                Text((muscle ?: "Все мышцы") + "  ▾")
            }
            DropdownMenu(expanded, { expanded = false }) {
                (listOf(null) + groups).forEach { group ->
                    DropdownMenuItem(
                        text = { Text(group ?: "Все мышцы") },
                        onClick = {
                            filter(group)
                            expanded = false
                        },
                    )
                }
            }
        }

        TextButton(today, Modifier.testTag("calendarToday")) { Text("Сегодня") }
    }
}

@Composable
private fun DayHeading(
    selectedDay: LocalDate,
    hasWorkouts: Boolean,
    empty: Boolean,
    muscle: String?,
) {
    Text(
        selectedDay.format(dayTitle),
        Modifier.testTag("calendarDetails"),
        style = MaterialTheme.typography.titleLarge,
        fontWeight = FontWeight.SemiBold,
    )
    if (!hasWorkouts) {
        Hint(
            when {
                empty -> "Здесь появятся завершённые тренировки."
                muscle != null -> "В этот день нет подходов для выбранной группы мышц."
                else -> "В этот день нет завершённых тренировок."
            },
        )
    }
}

@Composable
private fun CalendarWorkout(
    workout: Workout,
    exercises: Map<String, Exercise>,
) {
    val colors = MaterialTheme.colorScheme
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(workout.name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            workout.startedAt?.let { Hint(date(it)) }
            Text(summary(workout), color = colors.primary)
            workout.lifts.forEach { lift ->
                Text(exercises[lift.exerciseId]?.name ?: "Упражнение", fontWeight = FontWeight.Medium)
                lift.sets.forEachIndexed { index, set ->
                    val status = if (set.done) "" else "  ·  пропущен"
                    Hint("${index + 1}.   ${weightText(set.kg)} кг  ×  ${set.reps}$status")
                }
            }
        }
    }
}

private class CalendarPage(
    val weekly: Boolean,
    val selectedDay: LocalDate,
    val today: LocalDate,
    val counts: Map<LocalDate, Int>,
    val scale: List<Color>,
)

@Composable
private fun CalendarPeriods(
    settings: CalendarPage,
    select: (LocalDate) -> Unit,
) {
    val weekly = settings.weekly
    val selectedDay = settings.selectedDay
    // The origin stays fixed across page changes and state restoration.
    val anchor = LocalDate.ofEpochDay(rememberSaveable { selectedDay.toEpochDay() })
    val pager = rememberPagerState(initialPage = ORIGIN) { ORIGIN * 2 + 1 }

    fun period(page: Int): LocalDate {
        val offset = page.toLong() - ORIGIN
        return if (weekly) {
            anchor.monday().plusWeeks(offset)
        } else {
            anchor.withDayOfMonth(1).plusMonths(offset)
        }
    }
    LaunchedEffect(pager.settledPage) {
        val first = period(pager.settledPage)
        select(
            if (weekly) {
                first.plusDays(selectedDay.dayOfWeek.value - 1L)
            } else {
                first.withDayOfMonth(minOf(selectedDay.dayOfMonth, first.lengthOfMonth()))
            },
        )
    }

    val start = period(pager.currentPage)
    val title =
        if (weekly) {
            "${start.format(shortDate)} – ${start.plusDays(6).format(shortDate)}"
        } else {
            start.format(monthTitle).replaceFirstChar { it.titlecase(russian) }
        }

    CalendarHeader(title, pager)
    HorizontalPager(pager, Modifier.fillMaxWidth().testTag("calendarPager")) { page ->
        val first = period(page)
        val grid = first.monday()
        val weeks = if (weekly) 1 else (first.dayOfWeek.value - 1 + first.lengthOfMonth() + 6) / 7
        Column {
            repeat(weeks) { week ->
                Row {
                    repeat(7) { weekday ->
                        val day = grid.plusDays(7L * week + weekday)
                        if (!weekly && day.month != first.month) {
                            Spacer(Modifier.weight(1f))
                        } else {
                            CalendarDay(day, settings, select)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun CalendarHeader(
    title: String,
    pager: PagerState,
) {
    val scope = rememberCoroutineScope()

    Row(
        Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        IconButton(
            onClick = { scope.launch { pager.animateScrollToPage(pager.currentPage - 1) } },
            modifier = Modifier.testTag("calendarPrevious").semantics { contentDescription = "Предыдущий период" },
        ) { Text("‹", style = MaterialTheme.typography.headlineMedium) }
        Text(
            title,
            Modifier.weight(1f),
            textAlign = TextAlign.Center,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
        )
        IconButton(
            onClick = { scope.launch { pager.animateScrollToPage(pager.currentPage + 1) } },
            modifier = Modifier.testTag("calendarNext").semantics { contentDescription = "Следующий период" },
        ) { Text("›", style = MaterialTheme.typography.headlineMedium) }
    }
    Row {
        weekdays.forEach {
            Box(Modifier.weight(1f).padding(vertical = 6.dp), contentAlignment = Alignment.Center) { Hint(it) }
        }
    }
}

@Composable
private fun RowScope.CalendarDay(
    day: LocalDate,
    settings: CalendarPage,
    select: (LocalDate) -> Unit,
) {
    val counts = settings.counts
    val scale = settings.scale
    val selectedDay = settings.selectedDay
    val today = settings.today
    val description = remember(day) { day.format(dayTitle) }
    val count = counts[day] ?: 0
    val shape = RoundedCornerShape(12.dp)
    val colors = MaterialTheme.colorScheme
    val outline =
        if (day == selectedDay) {
            Modifier.border(2.dp, colors.onSurface, shape)
        } else {
            Modifier
        }
    Box(
        Modifier
            .weight(1f)
            .heightIn(min = 46.dp)
            .padding(2.dp)
            .clip(shape)
            .background(scale[level(count)])
            .then(outline)
            .testTag("calendarDay-$day")
            .semantics {
                selected = day == selectedDay
                contentDescription = "$description, подходов $count"
            }.clickable { select(day) },
        contentAlignment = Alignment.Center,
    ) {
        val ink = if (level(count) == scale.lastIndex) colors.onPrimary else colors.onSurface
        Text(
            day.dayOfMonth.toString(),
            color = ink,
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = if (day == selectedDay) FontWeight.Bold else FontWeight.Medium,
        )
        if (day == today) {
            Spacer(
                Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = 5.dp)
                    .size(10.dp, 3.dp)
                    .background(ink, shape),
            )
        }
    }
}
