package com.example.pulsetrack.workout.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.example.pulsetrack.workout.Lift
import com.example.pulsetrack.workout.LiftSet
import com.example.pulsetrack.workout.weightText

internal data class ExerciseInfo(
    val previous: Lift?,
    val lift: Lift,
    val title: String,
    val index: Int,
    val last: Boolean,
    val active: Boolean,
)

internal class LiftActions(
    private val id: String,
    private val actions: EditorActions,
) {
    fun onToggle(setId: String) = actions.onToggle(setId)

    fun onEdit(change: (Lift) -> Lift) {
        actions.onChange { current ->
            current.copy(
                lifts =
                    current.lifts.map {
                        if (it.id == id) change(it) else it
                    },
            )
        }
    }

    fun onMove(step: Int) {
        actions.onChange { current ->
            val lifts = current.lifts.toMutableList()
            val from = lifts.indexOfFirst { it.id == id }
            if (from >= 0 && from + step in lifts.indices) {
                lifts.add(from + step, lifts.removeAt(from))
            }
            current.copy(lifts = lifts)
        }
    }

    fun onRemove() {
        actions.onChange { current ->
            current.copy(lifts = current.lifts.filterNot { it.id == id })
        }
    }
}

@Composable
internal fun ExerciseCard(
    modifier: Modifier,
    drag: ExerciseDrag,
    info: ExerciseInfo,
    actions: LiftActions,
) {
    val index = info.index
    val title = info.title
    val lift = info.lift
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
                if (index > 0 || !info.last) DragHandle(drag, lift.id, index, title)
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
                ExerciseMenu(info, actions) { removing = true }
            }
            AnimatedVisibility(visible = expanded) {
                ExerciseContent(info, actions, { editingRest = true }, { editingSet = it })
            }
        }
    }
    info.ExerciseDialogs(actions, removing, editingRest, editingSet) {
        removing = false
        editingRest = false
        editingSet = null
    }
}

@Composable
private fun ExerciseContent(
    info: ExerciseInfo,
    actions: LiftActions,
    editRest: () -> Unit,
    editSet: (String) -> Unit,
) {
    val index = info.index
    val lift = info.lift
    Column {
        info.previous?.let { lastLift ->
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
            onClick = editRest,
            modifier = Modifier.testTag("editRest-$index"),
        ) {
            Text(if (lift.restSeconds == 0) "Без отдыха" else "Отдых · ${lift.restSeconds} с")
        }
        ExerciseSets(info, actions, editSet)
        TextButton(
            onClick = {
                actions.onEdit { current ->
                    val lastSet = current.sets.lastOrNull()
                    val next = LiftSet(reps = lastSet?.reps ?: 10, kg = lastSet?.kg ?: 0.0)
                    current.copy(sets = current.sets + next)
                }
            },
            modifier = Modifier.testTag("addSet-$index"),
        ) { Text("+ Подход") }
    }
}

@Composable
private fun ExerciseMenu(
    info: ExerciseInfo,
    actions: LiftActions,
    remove: () -> Unit,
) {
    val title = info.title
    var menu by remember { mutableStateOf(false) }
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
                enabled = info.index > 0,
                onClick = {
                    menu = false
                    actions.onMove(-1)
                },
            )
            DropdownMenuItem(
                text = { Text("Переместить ниже") },
                enabled = !info.last,
                onClick = {
                    menu = false
                    actions.onMove(1)
                },
            )
            DropdownMenuItem(
                text = { Text("Удалить упражнение", color = MaterialTheme.colorScheme.error) },
                onClick = {
                    menu = false
                    remove()
                },
            )
        }
    }
}

@Composable
private fun ExerciseSets(
    info: ExerciseInfo,
    actions: LiftActions,
    edit: (String) -> Unit,
) {
    val lift = info.lift
    val index = info.index
    val active = info.active
    val title = info.title
    lift.sets.forEachIndexed { position, set ->
        key(set.id) {
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            SwipeSet(active, set.done, "swipeSet-$index-$position", { actions.onToggle(set.id) }) {
                Row(
                    Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .testTag("editSet-$index-$position")
                        .clickable(onClickLabel = "Изменить подход") { edit(set.id) },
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
                        onCheckedChange = { actions.onToggle(set.id) },
                        modifier =
                            Modifier.testTag("toggleSet-$index-$position").semantics {
                                contentDescription = "$title, подход ${position + 1} выполнен"
                            },
                    )
                }
            }
        }
    }
}

@Composable
private fun ExerciseInfo.ExerciseDialogs(
    actions: LiftActions,
    removing: Boolean,
    editingRest: Boolean,
    editingSet: String?,
    dismiss: () -> Unit,
) {
    if (removing) {
        AlertDialog(
            modifier = Modifier.dismissKeyboardOnTap(),
            onDismissRequest = dismiss,
            title = { Text("Удалить упражнение?") },
            text = { Text("Из тренировки будут удалены «$title» и все его подходы.") },
            confirmButton = { TextButton(onClick = actions::onRemove) { Text("Удалить") } },
            dismissButton = { TextButton(onClick = dismiss) { Text("Отмена") } },
        )
    }
    if (editingRest) {
        RestDialog(lift.restSeconds, onDismiss = dismiss) { seconds ->
            actions.onEdit { it.copy(restSeconds = seconds) }
            dismiss()
        }
    }
    lift.sets.find { it.id == editingSet }?.let { set ->
        SetDialog(
            set = set,
            canDelete = lift.sets.size > 1,
            onDismiss = dismiss,
            onSubmit = { reps, kg ->
                actions.onEdit { current ->
                    current.copy(
                        sets =
                            current.sets.map {
                                if (it.id == set.id) it.copy(reps = reps, kg = kg) else it
                            },
                    )
                }
                dismiss()
            },
            onDelete = {
                actions.onEdit { current ->
                    if (current.sets.size == 1) {
                        current
                    } else {
                        current.copy(sets = current.sets.filterNot { it.id == set.id })
                    }
                }
                dismiss()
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
