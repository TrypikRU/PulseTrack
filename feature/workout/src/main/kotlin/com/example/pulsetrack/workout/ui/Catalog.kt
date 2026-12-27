package com.example.pulsetrack.workout.ui

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.pulsetrack.workout.*

@Composable
internal fun Catalog(
    data: TrainingData, pick: Boolean, search: CatalogSearch,
    save: (Exercise) -> Unit, back: () -> Unit, add: (Exercise) -> Unit
) {
    val filter by search.filter.collectAsStateWithLifecycle()
    val (query, muscle, gear, favorites) = filter
    val state by search.result.collectAsStateWithLifecycle()
    var creating by rememberSaveable { mutableStateOf(false) }
    var detail by rememberSaveable { mutableStateOf("") }
    val muscles = remember(data.exercises) { (data.exercises.map { it.muscle } + "Другое").distinct().sorted() }
    val equipment = remember(data.exercises) { (data.exercises.map { it.equipment } + "Другое").distinct().sorted() }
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
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    TextButton(back) { Text("Назад") }
                    TextButton({ creating = true }, Modifier.testTag("newExercise")) { Text("+ Своё упражнение") }
                }
                Heading(if (pick) "Добавить упражнение" else "Упражнения")
                Spacer(Modifier.height(12.dp))
                OutlinedTextField(query, { search.edit(filter.copy(query = it)) },
                    Modifier.fillMaxWidth().textInput().testTag("search"),
                    label = { Text("Поиск по названию") }, singleLine = true,
                    trailingIcon = {
                        if (query.isNotEmpty()) TextButton({ search.edit(filter.copy(query = "")) }) { Text("Сброс") }
                    })
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(favorites, { search.edit(filter.copy(favorites = !favorites)) }, { Text("★ Избранное") })
                    Choice("Мышцы", muscle, muscles) { search.edit(filter.copy(muscle = it)) }
                    Choice("Инвентарь", gear, equipment) { search.edit(filter.copy(gear = it)) }
                }
                when {
                    state is SearchResult.Error -> TextButton(search::retry) { Text("Ошибка поиска. Повторить") }
                    results == null -> Hint("Поиск…")
                    else -> Hint("Найдено: ${results.size}")
                }
            }
        }
        if (results != null && results.isEmpty()) item(span = { GridItemSpan(maxLineSpan) }) {
            Column {
                Text("Попробуйте другое название или измените фильтры.")
                TextButton({ search.edit(SearchFilter()) }) { Text("Сбросить фильтры") }
            }
        }
        items(results.orEmpty(), key = { it.id }) { exercise ->
            Card(onClick = { if (pick) add(exercise) else detail = exercise.id },
                modifier = Modifier.fillMaxWidth().testTag("exercise/${exercise.id}"),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)) {
                Row(Modifier.padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f).padding(start = 4.dp)) {
                        Text(exercise.name, style = MaterialTheme.typography.titleMedium)
                        Hint("${exercise.muscle}  ·  ${exercise.equipment}" + if (exercise.custom) "  ·  Своё" else "")
                    }
                    IconButton({ save(exercise.copy(favorite = !exercise.favorite)) },
                        Modifier.testTag("favorite/${exercise.id}").semantics {
                            contentDescription = if (exercise.favorite) "Убрать из избранного" else "В избранное"
                        }) {
                        Text(if (exercise.favorite) "★" else "☆", style = MaterialTheme.typography.headlineSmall,
                            color = MaterialTheme.colorScheme.primary)
                    }
                    if (pick) Text("+", style = MaterialTheme.typography.headlineSmall,
                        color = MaterialTheme.colorScheme.primary)
                }
            }
        }
    }
    if (creating) {
        var name by rememberSaveable { mutableStateOf(query.take(60)) }
        var group by rememberSaveable { mutableStateOf(muscle.ifEmpty { muscles.first() }) }
        var tool by rememberSaveable { mutableStateOf(gear.ifEmpty { equipment.first() }) }
        val exists = data.exercises.any { it.name.normalized() == name.normalized() }
        AlertDialog(modifier = Modifier.dismissKeyboardOnTap(), onDismissRequest = { creating = false },
            title = { Text("Своё упражнение") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    OutlinedTextField(name, { if (it.length <= 60) name = it }, Modifier.textInput().testTag("exerciseName"),
                        label = { Text("Название") }, singleLine = true, isError = exists)
                    if (exists) Text("Уже есть в справочнике", color = MaterialTheme.colorScheme.error)
                    Hint("Группа мышц")
                    Choice("Мышцы", group, muscles, false) { group = it }
                    Hint("Оборудование")
                    Choice("Инвентарь", tool, equipment, false) { tool = it }
                }
            },
            confirmButton = {
                TextButton({
                    val item = Exercise(name = name.trim(), muscle = group, equipment = tool, custom = true)
                    save(item)
                    creating = false
                    if (pick) add(item)
                    else search.edit(SearchFilter(query = item.name))
                }, Modifier.testTag("createExercise"), enabled = name.isNotBlank() && !exists) {
                    Text(if (pick) "Создать и добавить" else "Создать")
                }
            }, dismissButton = { TextButton({ creating = false }) { Text("Отмена") } })
    }
    data.exercises.find { it.id == detail }?.let { exercise ->
        val records = remember(data.history, detail) {
            data.history.mapNotNull { session ->
                val sets = session.lifts.filter { it.exerciseId == detail }.flatMap { it.sets }.filter { it.done }
                if (sets.isEmpty()) null else date(requireNotNull(session.startedAt)) to
                    sets.joinToString("  ·  ") { "${weightText(it.kg)} кг × ${it.reps}" }
            }
        }
        AlertDialog(modifier = Modifier.dismissKeyboardOnTap(), onDismissRequest = { detail = "" }, title = { Text(exercise.name) },
            text = {
                LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    item { Hint("${exercise.muscle}  ·  ${exercise.equipment}") }
                    item { Text("История подходов", style = MaterialTheme.typography.titleMedium) }
                    if (records.isEmpty()) item { Hint("Пока нет выполненных подходов.") }
                    items(records) { [day, sets] ->
                        Column {
                            Hint(day)
                            Text(sets)
                        }
                    }
                }
            }, confirmButton = { TextButton({ detail = "" }) { Text("Закрыть") } })
    }
}

@Composable
private fun Choice(label: String, value: String, options: List<String>, reset: Boolean = true,
                   change: (String) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    Box {
        FilterChip(value.isNotEmpty(), { expanded = true }, { Text(value.ifEmpty { label } + " ▾") })
        DropdownMenu(expanded, { expanded = false }) {
            if (reset) DropdownMenuItem({ Text("Все") }, { change(""); expanded = false })
            options.forEach { option ->
                DropdownMenuItem({ Text(option) }, { change(option); expanded = false })
            }
        }
    }
}
