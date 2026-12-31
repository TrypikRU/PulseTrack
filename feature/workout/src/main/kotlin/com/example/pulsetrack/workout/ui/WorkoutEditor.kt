package com.example.pulsetrack.workout.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.IconButton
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
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.example.pulsetrack.workout.Exercise
import com.example.pulsetrack.workout.Lift
import com.example.pulsetrack.workout.LiftSet
import com.example.pulsetrack.workout.Workout
import com.example.pulsetrack.workout.completedSets
import com.example.pulsetrack.workout.durationText
import com.example.pulsetrack.workout.weightText
import kotlinx.coroutines.delay
import kotlin.time.Duration.Companion.seconds

@Composable
internal fun WorkoutEditor(
    workout: Workout,
    exercises: List<Exercise>,
    onChange: ((Workout) -> Workout) -> Unit,
    onToggle: (String) -> Unit,
    onAddExercise: () -> Unit,
    onSaveTemplate: () -> Unit,
    onStart: () -> Unit,
    onFinish: () -> Unit,
    onDiscard: () -> Unit,
    onBack: () -> Unit,
    history: List<Workout> = emptyList(),
) = key(workout.id) {
    val active = workout.startedAt != null
    val names = remember(exercises) { exercises.associate { it.id to it.name } }
    val previous =
        remember(history) {
            history
                .asSequence()
                .filter { it.finishedAt != null }
                .sortedByDescending { it.finishedAt }
                .flatMap { it.lifts }
                .filter { lift -> lift.sets.any { it.done } }
                .distinctBy { it.exerciseId }
                .associateBy { it.exerciseId }
        }
    val list = rememberLazyListState()
    val header: @Composable () -> Unit = {
        EditorHeader(workout, onBack, onStart, onFinish) {
            onChange { it.copy(restUntil = null, restSetId = null) }
        }
    }
    EditorLayout { pinned ->
        if (pinned) header()
        ReorderArea(list, workout.lifts, names, onChange) { drag ->
            LazyColumn(
                state = list,
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                item("name") {
                    if (!pinned) header()
                    OutlinedTextField(
                        value = workout.name,
                        onValueChange = { name ->
                            if (name.length <= 60) onChange { it.copy(name = name) }
                        },
                        label = { Text("Название тренировки") },
                        singleLine = true,
                        isError = workout.name.isBlank(),
                        modifier = Modifier.fillMaxWidth().textInput().testTag("workoutName"),
                    )
                }
                if (workout.lifts.isEmpty()) {
                    item("empty") {
                        Text(
                            "Добавьте упражнение из справочника, чтобы задать подходы, вес и отдых.",
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                itemsIndexed(workout.lifts, key = { _, lift -> lift.id }) { index, lift ->
                    ExerciseCard(
                        modifier = Modifier.animateItem(),
                        drag = drag,
                        previous = previous[lift.exerciseId],
                        lift = lift,
                        title = names[lift.exerciseId] ?: "Упражнение",
                        index = index,
                        last = index == workout.lifts.lastIndex,
                        active = active,
                        onToggle = onToggle,
                        onEdit = { change ->
                            onChange { current ->
                                current.copy(
                                    lifts =
                                        current.lifts.map {
                                            if (it.id == lift.id) change(it) else it
                                        },
                                )
                            }
                        },
                        onMove = { step ->
                            onChange { current ->
                                val lifts = current.lifts.toMutableList()
                                val from = lifts.indexOfFirst { it.id == lift.id }
                                if (from >= 0 && from + step in lifts.indices) {
                                    lifts.add(from + step, lifts.removeAt(from))
                                }
                                current.copy(lifts = lifts)
                            }
                        },
                        onRemove = {
                            onChange { current ->
                                current.copy(lifts = current.lifts.filterNot { it.id == lift.id })
                            }
                        },
                    )
                }
                item("actions") {
                    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                        FilledTonalButton(
                            onClick = onAddExercise,
                            modifier = Modifier.fillMaxWidth().testTag("addExercise"),
                        ) { Text("Добавить упражнение") }
                        if (!active) {
                            OutlinedButton(
                                onClick = onSaveTemplate,
                                enabled = workout.lifts.isNotEmpty() && workout.name.isNotBlank(),
                                modifier = Modifier.fillMaxWidth().testTag("saveTemplate"),
                            ) { Text("Сохранить как шаблон") }
                        }
                        TextButton(onClick = onDiscard) {
                            Text(
                                if (active) "Отменить тренировку" else "Удалить план",
                                color = MaterialTheme.colorScheme.error,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun EditorLayout(content: @Composable (pinned: Boolean) -> Unit) {
    BoxWithConstraints(Modifier.widthIn(max = 600.dp).fillMaxSize().imePadding()) {
        val pinned = maxHeight >= (200 * LocalDensity.current.fontScale.coerceAtLeast(1f)).dp
        // Keep the header in the name item on short screens so drag indices stay unchanged.
        Column(Modifier.fillMaxSize()) { content(pinned) }
    }
}

@Composable
private fun EditorHeader(
    workout: Workout,
    onBack: () -> Unit,
    onStart: () -> Unit,
    onFinish: () -> Unit,
    onSkip: () -> Unit,
) {
    val start = workout.startedAt
    val now by produceState(System.currentTimeMillis(), start, workout.restUntil) {
        while (start != null) {
            value = System.currentTimeMillis()
            delay(1.seconds)
        }
    }
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        TextButton(onClick = onBack) { Text("Назад") }
        Text(
            text = if (start == null) "План" else durationText((now - start).coerceAtLeast(0) / 1000),
            modifier = Modifier.weight(1f).padding(horizontal = 4.dp).semantics { heading() },
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.primary,
        )
        if (start == null) {
            Button(
                onClick = onStart,
                enabled = workout.lifts.isNotEmpty() && workout.name.isNotBlank(),
                modifier = Modifier.testTag("startWorkout"),
            ) { Text("Начать") }
        } else {
            Button(
                onClick = onFinish,
                enabled = workout.name.isNotBlank() && workout.completedSets > 0,
                modifier = Modifier.testTag("finishWorkout"),
            ) {
                Text("Завершить")
            }
        }
    }
    val rest = (workout.restUntil ?: 0L) - now
    if (rest > 0) {
        Surface(
            color = MaterialTheme.colorScheme.secondaryContainer,
            shape = MaterialTheme.shapes.medium,
            modifier = Modifier.padding(horizontal = 16.dp),
        ) {
            Row(
                Modifier.padding(horizontal = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                val seconds =
                    workout.lifts
                        .find { lift ->
                            lift.sets.any { it.id == workout.restSetId }
                        }?.restSeconds ?: 0
                RestProgress(rest, seconds, workout.restUntil)
                Text(
                    "Отдых  " + durationText((rest + 999) / 1000),
                    Modifier.weight(1f),
                    style = MaterialTheme.typography.titleMedium,
                )
                TextButton(onClick = onSkip, modifier = Modifier.testTag("skipRest")) {
                    Text("Пропустить")
                }
            }
        }
    }
}

@Composable
private fun ExerciseCard(
    modifier: Modifier,
    drag: ExerciseDrag,
    previous: Lift?,
    lift: Lift,
    title: String,
    index: Int,
    last: Boolean,
    active: Boolean,
    onToggle: (String) -> Unit,
    onEdit: ((Lift) -> Lift) -> Unit,
    onMove: (Int) -> Unit,
    onRemove: () -> Unit,
) {
    var menu by remember { mutableStateOf(false) }
    var editingRest by rememberSaveable { mutableStateOf(false) }
    var editingSet by rememberSaveable { mutableStateOf<String?>(null) }
    var removing by rememberSaveable { mutableStateOf(false) }
    var expanded by rememberSaveable { mutableStateOf(true) }
    Surface(
        modifier = modifier,
        shape = MaterialTheme.shapes.large,
        color =
            if (drag.target == lift.id) {
                MaterialTheme.colorScheme.primaryContainer
            } else {
                MaterialTheme.colorScheme.surfaceContainer
            },
    ) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (index > 0 || !last) DragHandle(drag, lift.id, index, title)
                Text(
                    "${index + 1}. $title  " + if (expanded) "▴" else "▾",
                    Modifier
                        .weight(1f)
                        .testTag("expandExercise-$index")
                        .semantics { heading() }
                        .clickable(onClickLabel = if (expanded) "Свернуть" else "Раскрыть") {
                            expanded = !expanded
                        }.padding(vertical = 12.dp),
                    style = MaterialTheme.typography.titleMedium,
                )
                Box {
                    IconButton(onClick = { menu = true }) {
                        Text(
                            "•••",
                            Modifier.semantics { contentDescription = "Действия с упражнением $title" },
                        )
                    }
                    DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                        DropdownMenuItem(
                            text = { Text("Переместить выше") },
                            enabled = index > 0,
                            onClick = {
                                menu = false
                                onMove(-1)
                            },
                        )
                        DropdownMenuItem(
                            text = { Text("Переместить ниже") },
                            enabled = !last,
                            onClick = {
                                menu = false
                                onMove(1)
                            },
                        )
                        DropdownMenuItem(
                            text = { Text("Удалить упражнение", color = MaterialTheme.colorScheme.error) },
                            onClick = {
                                menu = false
                                removing = true
                            },
                        )
                    }
                }
            }
            AnimatedVisibility(visible = expanded) {
                Column {
                    previous?.let { lastLift ->
                        Text(
                            "В прошлый раз · " +
                                lastLift.sets.filter { it.done }.joinToString(" · ") {
                                    "${it.reps} × ${weightText(it.kg)} кг"
                                },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    TextButton(
                        onClick = { editingRest = true },
                        modifier = Modifier.testTag("editRest-$index"),
                    ) {
                        Text(if (lift.restSeconds == 0) "Без отдыха" else "Отдых · ${lift.restSeconds} с")
                    }
                    lift.sets.forEachIndexed { position, set ->
                        key(set.id) {
                            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                            SwipeSet(active, set.done, "swipeSet-$index-$position", { onToggle(set.id) }) {
                                Row(
                                    Modifier
                                        .weight(1f)
                                        .heightIn(min = 48.dp)
                                        .testTag("editSet-$index-$position")
                                        .clickable(onClickLabel = "Изменить подход") { editingSet = set.id },
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Text(
                                        "№${position + 1}",
                                        Modifier.padding(end = 12.dp),
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        style = MaterialTheme.typography.labelLarge,
                                    )
                                    Text(
                                        "${set.reps} повт.  ×  ${weightText(set.kg)} кг",
                                        color =
                                            if (set.done) {
                                                MaterialTheme.colorScheme.secondary
                                            } else {
                                                MaterialTheme.colorScheme.primary
                                            },
                                        style = MaterialTheme.typography.titleSmall,
                                    )
                                }
                                if (active) {
                                    Checkbox(
                                        checked = set.done,
                                        onCheckedChange = { onToggle(set.id) },
                                        modifier =
                                            Modifier.testTag("toggleSet-$index-$position").semantics {
                                                contentDescription = "$title, подход ${position + 1} выполнен"
                                            },
                                    )
                                }
                            }
                        }
                    }
                    TextButton(
                        onClick = {
                            onEdit { current ->
                                val previous = current.sets.lastOrNull()
                                val next = LiftSet(reps = previous?.reps ?: 10, kg = previous?.kg ?: 0.0)
                                current.copy(sets = current.sets + next)
                            }
                        },
                        modifier = Modifier.testTag("addSet-$index"),
                    ) { Text("+ Подход") }
                }
            }
        }
    }
    if (removing) {
        AlertDialog(
            modifier = Modifier.dismissKeyboardOnTap(),
            onDismissRequest = { removing = false },
            title = { Text("Удалить упражнение?") },
            text = { Text("Из тренировки будут удалены «$title» и все его подходы.") },
            confirmButton = { TextButton(onClick = onRemove) { Text("Удалить") } },
            dismissButton = { TextButton(onClick = { removing = false }) { Text("Отмена") } },
        )
    }
    if (editingRest) {
        RestDialog(lift.restSeconds, onDismiss = { editingRest = false }) { seconds ->
            onEdit { it.copy(restSeconds = seconds) }
            editingRest = false
        }
    }
    lift.sets.find { it.id == editingSet }?.let { set ->
        SetDialog(
            set = set,
            canDelete = lift.sets.size > 1,
            onDismiss = { editingSet = null },
            onSubmit = { reps, kg ->
                onEdit { current ->
                    current.copy(
                        sets =
                            current.sets.map {
                                if (it.id == set.id) it.copy(reps = reps, kg = kg) else it
                            },
                    )
                }
                editingSet = null
            },
            onDelete = {
                onEdit { current ->
                    if (current.sets.size == 1) {
                        current
                    } else {
                        current.copy(sets = current.sets.filterNot { it.id == set.id })
                    }
                }
                editingSet = null
            },
        )
    }
}

private val weightPattern = Regex("""[0-9]{1,4}([.,][0-9]{1,2})?""")

@Composable
private fun SetDialog(
    set: LiftSet,
    canDelete: Boolean,
    onDismiss: () -> Unit,
    onSubmit: (Int, Double) -> Unit,
    onDelete: () -> Unit,
) {
    var reps by rememberSaveable { mutableStateOf(set.reps.toString()) }
    var kg by rememberSaveable { mutableStateOf(weightText(set.kg)) }
    val count = reps.toIntOrNull()?.takeIf { it in 1..999 }
    val weight =
        kg
            .takeIf(weightPattern::matches)
            ?.replace(',', '.')
            ?.toDoubleOrNull()
            ?.takeIf { it in 0.0..9999.0 }
    AlertDialog(
        modifier = Modifier.dismissKeyboardOnTap(),
        onDismissRequest = onDismiss,
        title = { Text("Подход") },
        text = {
            Column(
                Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedTextField(
                    value = reps,
                    onValueChange = { reps = it },
                    label = { Text("Повторения") },
                    supportingText = { Text("От 1 до 999") },
                    isError = count == null,
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.textInput().testTag("setReps"),
                )
                OutlinedTextField(
                    value = kg,
                    onValueChange = { kg = it },
                    label = { Text("Вес, кг") },
                    supportingText = { Text("0–9999, до двух знаков после запятой") },
                    isError = weight == null,
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    modifier = Modifier.textInput().testTag("setWeight"),
                )
                if (canDelete) {
                    TextButton(onClick = onDelete) {
                        Text("Удалить подход", color = MaterialTheme.colorScheme.error)
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = count != null && weight != null,
                onClick = { if (count != null && weight != null) onSubmit(count, weight) },
                modifier = Modifier.testTag("confirmSet"),
            ) { Text("Сохранить") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Отмена") } },
    )
}

@Composable
private fun RestDialog(
    initial: Int,
    onDismiss: () -> Unit,
    onSubmit: (Int) -> Unit,
) {
    var value by rememberSaveable { mutableStateOf(initial.toString()) }
    val seconds = value.toIntOrNull()?.takeIf { it in 0..3600 }
    AlertDialog(
        modifier = Modifier.dismissKeyboardOnTap(),
        onDismissRequest = onDismiss,
        title = { Text("Отдых между подходами") },
        text = {
            OutlinedTextField(
                value = value,
                onValueChange = { value = it },
                label = { Text("Секунды") },
                supportingText = { Text("0–3600. Введите 0, чтобы отключить таймер.") },
                isError = seconds == null,
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                modifier = Modifier.textInput().testTag("restSeconds"),
            )
        },
        confirmButton = {
            TextButton(
                enabled = seconds != null,
                onClick = { if (seconds != null) onSubmit(seconds) },
                modifier = Modifier.testTag("confirmRest"),
            ) { Text("Сохранить") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Отмена") } },
    )
}
