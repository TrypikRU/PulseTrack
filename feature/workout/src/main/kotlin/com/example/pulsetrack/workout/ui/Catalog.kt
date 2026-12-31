package com.example.pulsetrack.workout.ui

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.pulsetrack.workout.Exercise
import com.example.pulsetrack.workout.TrainingData
import com.example.pulsetrack.workout.weightText

@Composable
internal fun Catalog(
    data: TrainingData,
    search: CatalogSearch,
    save: (Exercise) -> Unit,
    back: () -> Unit,
    add: ((Exercise) -> Unit)?,
) {
    val pick = add != null
    val filter by search.filter.collectAsStateWithLifecycle()
    val state by search.result.collectAsStateWithLifecycle()
    var creating by rememberSaveable { mutableStateOf(false) }
    var detail by rememberSaveable { mutableStateOf("") }
    val options = remember(data.exercises) { CatalogOptions(data.exercises) }
    val results = (state as? SearchResult.Matches)?.takeIf { it.filter == filter }?.items
    LazyVerticalGrid(
        columns = GridCells.Adaptive((320 * LocalDensity.current.fontScale.coerceAtLeast(1f)).dp),
        modifier = Modifier.fillMaxSize().imePadding(),
        contentPadding = PaddingValues(16.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        item(span = { GridItemSpan(maxLineSpan) }) {
            Column {
                CatalogHeader(pick, back) { creating = true }
                CatalogFilters(filter, options, search)
                when {
                    state is SearchResult.Error -> TextButton(search::retry) { Text("Ошибка поиска. Повторить") }
                    results == null -> Hint("Поиск…")
                    else -> Hint("Найдено: ${results.size}")
                }
            }
        }
        if (results != null && results.isEmpty()) {
            item(span = { GridItemSpan(maxLineSpan) }) {
                Column {
                    Text("Попробуйте другое название или измените фильтры.")
                    TextButton({ search.edit(SearchFilter()) }) { Text("Сбросить фильтры") }
                }
            }
        }
        items(results.orEmpty(), key = { it.id }) { exercise ->
            ExerciseItem(exercise, pick, save) {
                if (add != null) add(exercise) else detail = exercise.id
            }
        }
    }
    if (creating) {
        CreateExerciseDialog(
            options,
            filter,
            if (pick) "Создать и добавить" else "Создать",
            { creating = false },
        ) { item ->
            save(item)
            creating = false
            if (add != null) add(item) else search.edit(SearchFilter(query = item.name))
        }
    }
    if (detail.isNotEmpty()) {
        data.exercises.find { it.id == detail }?.let { exercise ->
            ExerciseHistory(data, exercise) { detail = "" }
        }
    }
}

@Composable
private fun CatalogHeader(
    pick: Boolean,
    back: () -> Unit,
    create: () -> Unit,
) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        TextButton(back) { Text("Назад") }
        TextButton(create, Modifier.testTag("newExercise")) { Text("+ Своё упражнение") }
    }
    Heading(if (pick) "Добавить упражнение" else "Упражнения")
    Spacer(Modifier.height(12.dp))
}

@Composable
private fun CatalogFilters(
    filter: SearchFilter,
    options: CatalogOptions,
    search: CatalogSearch,
) {
    OutlinedTextField(
        filter.query,
        { search.edit(filter.copy(query = it)) },
        Modifier.fillMaxWidth().textInput().testTag("search"),
        label = { Text("Поиск по названию") },
        singleLine = true,
        trailingIcon = {
            if (filter.query.isNotEmpty()) {
                TextButton(
                    { search.edit(filter.copy(query = "")) },
                ) { Text("Сброс") }
            }
        },
    )
    Row(
        Modifier.horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        FilterChip(
            filter.favorites,
            { search.edit(filter.copy(favorites = !filter.favorites)) },
            { Text("★ Избранное") },
        )
        Choice("Мышцы", filter.muscle, options.muscles) { search.edit(filter.copy(muscle = it)) }
        Choice("Инвентарь", filter.gear, options.equipment) { search.edit(filter.copy(gear = it)) }
    }
}

@Composable
private fun ExerciseItem(
    exercise: Exercise,
    pick: Boolean,
    save: (Exercise) -> Unit,
    open: () -> Unit,
) {
    Card(
        onClick = open,
        modifier = Modifier.fillMaxWidth().testTag("exercise/${exercise.id}"),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
    ) {
        Row(Modifier.padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f).padding(start = 4.dp)) {
                Text(exercise.name, style = MaterialTheme.typography.titleMedium)
                Hint("${exercise.muscle}  ·  ${exercise.equipment}" + if (exercise.custom) "  ·  Своё" else "")
            }
            IconButton(
                { save(exercise.copy(favorite = !exercise.favorite)) },
                Modifier.testTag("favorite/${exercise.id}").semantics {
                    contentDescription = if (exercise.favorite) "Убрать из избранного" else "В избранное"
                },
            ) {
                Text(
                    if (exercise.favorite) "★" else "☆",
                    style = MaterialTheme.typography.headlineSmall,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
            if (pick) {
                Text(
                    "+",
                    style = MaterialTheme.typography.headlineSmall,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
        }
    }
}

private const val NAME_LIMIT = 60

@Composable
private fun CreateExerciseDialog(
    options: CatalogOptions,
    filter: SearchFilter,
    confirmLabel: String,
    dismiss: () -> Unit,
    onCreate: (Exercise) -> Unit,
) {
    var name by rememberSaveable { mutableStateOf(filter.query.take(NAME_LIMIT)) }
    var group by rememberSaveable { mutableStateOf(filter.muscle.ifEmpty { options.muscles.first() }) }
    var tool by rememberSaveable { mutableStateOf(filter.gear.ifEmpty { options.equipment.first() }) }
    val exists = options.exercises.any { it.name.normalized() == name.normalized() }
    AlertDialog(
        modifier = Modifier.dismissKeyboardOnTap(),
        onDismissRequest = dismiss,
        title = { Text("Своё упражнение") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                OutlinedTextField(
                    name,
                    {
                        if (it.length <= NAME_LIMIT) name = it
                    },
                    Modifier.textInput().testTag("exerciseName"),
                    label = { Text("Название") },
                    singleLine = true,
                    isError = exists,
                )
                if (exists) Text("Уже есть в справочнике", color = MaterialTheme.colorScheme.error)
                Hint("Группа мышц")
                Choice("Мышцы", group, options.muscles, false) { group = it }
                Hint("Оборудование")
                Choice("Инвентарь", tool, options.equipment, false) { tool = it }
            }
        },
        confirmButton = {
            TextButton({
                val item = Exercise(name = name.trim(), muscle = group, equipment = tool, custom = true)
                onCreate(item)
            }, Modifier.testTag("createExercise"), enabled = name.isNotBlank() && !exists) {
                Text(confirmLabel)
            }
        },
        dismissButton = { TextButton(dismiss) { Text("Отмена") } },
    )
}

@Composable
private fun ExerciseHistory(
    data: TrainingData,
    exercise: Exercise,
    dismiss: () -> Unit,
) {
    val records =
        remember(data.history, exercise.id) {
            data.history.mapNotNull { session ->
                val sets =
                    session.lifts
                        .filter { it.exerciseId == exercise.id }
                        .flatMap { it.sets }
                        .filter { it.done }
                if (sets.isEmpty()) {
                    null
                } else {
                    date(requireNotNull(session.startedAt)) to
                        sets.joinToString("  ·  ") { "${weightText(it.kg)} кг × ${it.reps}" }
                }
            }
        }
    AlertDialog(
        modifier = Modifier.dismissKeyboardOnTap(),
        onDismissRequest = dismiss,
        title = { Text(exercise.name) },
        text = {
            LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                item { Hint("${exercise.muscle}  ·  ${exercise.equipment}") }
                item { Text("История подходов", style = MaterialTheme.typography.titleMedium) }
                if (records.isEmpty()) item { Hint("Пока нет выполненных подходов.") }
                items(records) { record ->
                    Column {
                        Hint(record.first)
                        Text(record.second)
                    }
                }
            }
        },
        confirmButton = { TextButton(dismiss) { Text("Закрыть") } },
    )
}

@Composable
private fun Choice(
    label: String,
    value: String,
    options: List<String>,
    reset: Boolean = true,
    change: (String) -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }
    Box {
        FilterChip(value.isNotEmpty(), { expanded = true }, { Text(value.ifEmpty { label } + " ▾") })
        DropdownMenu(expanded, { expanded = false }) {
            if (reset) {
                DropdownMenuItem({ Text("Все") }, {
                    change("")
                    expanded = false
                })
            }
            options.forEach { option ->
                DropdownMenuItem({ Text(option) }, {
                    change(option)
                    expanded = false
                })
            }
        }
    }
}
