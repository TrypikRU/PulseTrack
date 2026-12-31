package com.example.pulsetrack.workout.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.createSavedStateHandle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.pulsetrack.workout.TrainingData
import com.example.pulsetrack.workout.Workout
import com.example.pulsetrack.workout.completedSets
import com.example.pulsetrack.workout.durationText
import com.example.pulsetrack.workout.totalSets
import com.example.pulsetrack.workout.volumeKg
import com.example.pulsetrack.workout.weightText
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

private enum class Page { List, Editor, Pick, Catalog, Details }

private enum class Prompt { Finish, Discard, Template, Delete }

@Composable
fun WorkoutScreen(
    vm: WorkoutViewModel,
    modifier: Modifier = Modifier,
    openCurrent: Boolean = false,
    onOpened: () -> Unit = {},
    health: @Composable (String) -> Unit,
) {
    val data by vm.data.collectAsStateWithLifecycle()
    val failed by vm.failed.collectAsStateWithLifecycle()
    val status by vm.saveStatus.collectAsStateWithLifecycle()
    Box(modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        val snapshot = data
        when {
            failed -> Button(vm::load, Modifier.align(Alignment.Center)) { Text("Повторить загрузку") }
            snapshot == null || status == SaveStatus.Closing ->
                CircularProgressIndicator(
                    Modifier.align(Alignment.Center),
                )
            else ->
                Column(
                    Modifier.widthIn(max = 1120.dp).fillMaxSize(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    if (status == SaveStatus.Unsaved) {
                        Surface(color = MaterialTheme.colorScheme.errorContainer) {
                            Row(
                                Modifier.fillMaxWidth().padding(horizontal = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text("Тренировка не сохранена", Modifier.weight(1f))
                                TextButton(vm::retrySave) { Text("Повторить") }
                            }
                        }
                    }
                    TrainingPages(snapshot, vm, openCurrent, onOpened, health)
                }
        }
    }
}

@Composable
private fun TrainingPages(
    data: TrainingData,
    vm: WorkoutViewModel,
    openCurrent: Boolean,
    onOpened: () -> Unit,
    health: @Composable (String) -> Unit,
) {
    var page by rememberSaveable { mutableStateOf(Page.List) }
    var prompt by rememberSaveable { mutableStateOf<Prompt?>(null) }
    var selected by rememberSaveable { mutableStateOf("") }
    val current = data.current
    LaunchedEffect(openCurrent) {
        if (openCurrent) {
            page = if (current == null) Page.List else Page.Editor
            prompt = null
            onOpened()
        }
    }
    val plan = data.templates.find { it.id == selected }
    val details = plan ?: data.history.find { it.id == selected }

    fun back() {
        page = if (page == Page.Pick) Page.Editor else Page.List
    }
    BackHandler(page != Page.List) { back() }
    when (page) {
        Page.Editor if current != null ->
            WorkoutEditor(
                current,
                data.exercises,
                vm::change,
                vm::toggle,
                { page = Page.Pick },
                { prompt = Prompt.Template },
                vm::start,
                { prompt = Prompt.Finish },
                { prompt = Prompt.Discard },
                ::back,
                data.history,
            )
        Page.Catalog, Page.Pick ->
            Catalog(
                data,
                page == Page.Pick,
                viewModel(key = "catalog-$page") { CatalogSearch(createSavedStateHandle(), vm.data) },
                vm::saveExercise,
                ::back,
            ) {
                vm.add(it)
                page = Page.Editor
            }
        Page.Details if details != null ->
            Summary(
                details,
                data,
                ::back,
                {
                    vm.create(details)
                    page = Page.Editor
                },
                { prompt = Prompt.Delete },
                health,
            )
        else ->
            TrainingList(data, {
                if (current == null) vm.create()
                page = Page.Editor
            }, { page = Page.Catalog }) {
                selected = it.id
                page = Page.Details
            }
    }
    val ask = prompt ?: return
    var title by rememberSaveable(ask) { mutableStateOf(current?.name.orEmpty()) }
    val replace = data.templates.any { it.name.equals(title.trim(), ignoreCase = true) }
    val action =
        when (ask) {
            Prompt.Finish -> "Завершить"
            Prompt.Template -> if (replace) "Обновить" else "Сохранить"
            else -> "Удалить"
        }
    AlertDialog(
        modifier = Modifier.dismissKeyboardOnTap(),
        onDismissRequest = { prompt = null },
        title = {
            Text(
                when (ask) {
                    Prompt.Finish -> "Завершить тренировку?"
                    Prompt.Discard -> "Удалить текущую тренировку?"
                    Prompt.Delete -> "Удалить шаблон?"
                    Prompt.Template -> "Название шаблона"
                },
            )
        },
        text = {
            when (ask) {
                Prompt.Finish -> {
                    val progress = "${current?.completedSets} из ${current?.totalSets}"
                    Text("Выполнено подходов: $progress. В объём войдут только выполненные.")
                }
                Prompt.Discard -> Text("Текущая запись будет удалена без сохранения в историю.")
                Prompt.Delete -> Text("«${plan?.name}» исчезнет из шаблонов. История сохранится.")
                Prompt.Template ->
                    OutlinedTextField(
                        title,
                        { if (it.length <= 60) title = it },
                        Modifier.textInput(),
                        singleLine = true,
                        supportingText = {
                            if (replace) Text("Шаблон с этим именем будет заменён.")
                        },
                    )
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    when (ask) {
                        Prompt.Finish, Prompt.Discard -> {
                            vm.close(ask == Prompt.Finish)
                            page = Page.List
                        }
                        Prompt.Template -> vm.saveTemplate(title)
                        Prompt.Delete -> {
                            vm.deleteTemplate(selected)
                            page = Page.List
                        }
                    }
                    prompt = null
                },
                enabled = ask != Prompt.Template || title.isNotBlank(),
                modifier = Modifier.testTag("confirmWorkout"),
            ) { Text(action) }
        },
        dismissButton = { TextButton({ prompt = null }) { Text("Отмена") } },
    )
}

@Composable
private fun TrainingList(
    data: TrainingData,
    edit: () -> Unit,
    catalog: () -> Unit,
    open: (Workout) -> Unit,
) {
    val current = data.current
    LazyColumn(
        Modifier.widthIn(max = 600.dp).fillMaxSize(),
        contentPadding = PaddingValues(20.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            Text("PulseTrack", color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold)
            Text("Тренировки", style = MaterialTheme.typography.headlineLarge)
        }
        item {
            Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer)) {
                Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        when {
                            current == null -> "Новая тренировка"
                            current.startedAt == null -> "План  ·  ${current.name}"
                            else -> "В процессе  ·  ${current.name}"
                        },
                        style = MaterialTheme.typography.headlineSmall,
                    )
                    Text(
                        current?.let { "${it.lifts.size} упр.   ·   ${it.completedSets} из ${it.totalSets} подх." }
                            ?: "Выберите упражнения, задайте вес, повторения и время отдыха.",
                    )
                    Button(edit, Modifier.fillMaxWidth().testTag("openWorkout")) {
                        Text(if (current == null) "Создать тренировку" else "Продолжить")
                    }
                }
            }
        }
        item {
            OutlinedButton(catalog, Modifier.fillMaxWidth().testTag("catalog")) {
                Text("Справочник упражнений  ·  ${data.exercises.size}")
            }
        }
        item { Heading("Шаблоны") }
        if (data.templates.isEmpty()) item { Hint("Сохраните план как шаблон, чтобы повторять его.") }
        items(data.templates, key = { it.id }) { SessionCard(it) { open(it) } }
        item { Heading("История") }
        if (data.history.isEmpty()) item { Hint("Здесь появятся завершённые тренировки.") }
        items(data.history, key = { it.id }) { SessionCard(it) { open(it) } }
    }
}

@Composable
internal fun Heading(text: String) =
    Text(
        text,
        style = MaterialTheme.typography.titleLarge,
        fontWeight = FontWeight.SemiBold,
    )

@Composable
internal fun Hint(text: String) =
    Text(
        text,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        style = MaterialTheme.typography.bodyMedium,
    )

private val dateFormat = DateTimeFormatter.ofPattern("d MMM yyyy  ·  HH:mm", Locale.forLanguageTag("ru"))

internal fun date(time: Long) = dateFormat.format(Instant.ofEpochMilli(time).atZone(ZoneId.systemDefault()))

@Composable
internal fun SessionCard(
    workout: Workout,
    open: () -> Unit,
) {
    Card(
        onClick = open,
        modifier =
            Modifier.fillMaxWidth().testTag(if (workout.finishedAt == null) "templateCard" else "historyCard"),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            workout.startedAt?.let { Hint(date(it)) }
            Text(workout.name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            Hint(summary(workout))
        }
    }
}

internal fun summary(workout: Workout): String =
    with(workout) {
        val start = startedAt
        val end = finishedAt
        if (start == null || end == null) {
            "${lifts.size} упр.   ·   $totalSets подх."
        } else {
            "${durationText(
                Duration.ofMillis(end - start).seconds,
            )}   ·   $completedSets подх.   ·   ${weightText(volumeKg)} кг"
        }
    }

@Composable
private fun Summary(
    workout: Workout,
    data: TrainingData,
    back: () -> Unit,
    repeat: () -> Unit,
    delete: () -> Unit,
    health: @Composable (String) -> Unit,
) {
    val template = workout.finishedAt == null
    LazyColumn(
        Modifier.widthIn(max = 600.dp).fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item { TextButton(back) { Text("Назад") } }
        item {
            Heading(workout.name)
            workout.startedAt?.let { Hint(date(it)) }
            Text(summary(workout), color = MaterialTheme.colorScheme.primary)
            if (!template) health(workout.id)
        }
        items(workout.lifts, key = { it.id }) { lift ->
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    Text(
                        data.exercises
                            .find { it.id == lift.exerciseId }
                            ?.name
                            .orEmpty(),
                        style = MaterialTheme.typography.titleMedium,
                    )
                    Hint("Отдых: ${lift.restSeconds} с")
                    lift.sets.forEachIndexed { index, set ->
                        val status =
                            when {
                                template -> ""
                                set.done -> "   ✓"
                                else -> "   пропущен"
                            }
                        Text("${index + 1}.   ${weightText(set.kg)} кг  ×  ${set.reps}$status")
                    }
                }
            }
        }
        item {
            Button(repeat, Modifier.fillMaxWidth().testTag("usePlan"), enabled = data.current == null) {
                Text(if (template) "Создать по шаблону" else "Повторить тренировку")
            }
            if (data.current != null) Hint("Сначала завершите или удалите текущую тренировку.")
            if (template) TextButton(delete) { Text("Удалить шаблон", color = MaterialTheme.colorScheme.error) }
        }
    }
}
