package com.example.pulsetrack.workout.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.example.pulsetrack.workout.Exercise
import com.example.pulsetrack.workout.Workout
import com.example.pulsetrack.workout.completedSets
import com.example.pulsetrack.workout.durationText
import kotlinx.coroutines.delay
import kotlin.time.Duration.Companion.seconds

internal data class EditorActions(
    val onChange: ((Workout) -> Workout) -> Unit,
    val onToggle: (String) -> Unit,
    val onStart: () -> Unit,
)

internal data class EditorNavigation(
    val onAddExercise: () -> Unit,
    val onSaveTemplate: () -> Unit,
    val onFinish: () -> Unit,
    val onDiscard: () -> Unit,
    val onBack: () -> Unit,
)

@Composable
internal fun WorkoutEditor(
    workout: Workout,
    exercises: List<Exercise>,
    history: List<Workout>,
    actions: EditorActions,
    navigation: EditorNavigation,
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
        EditorHeader(workout, navigation.onBack, actions.onStart, navigation.onFinish) {
            actions.onChange { it.copy(restUntil = null, restSetId = null) }
        }
    }
    EditorLayout { pinned ->
        if (pinned) header()
        ReorderArea(list, workout.lifts, names, actions.onChange) { drag ->
            LazyColumn(
                state = list,
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                item("name") {
                    if (!pinned) header()
                    WorkoutName(workout.name, actions.onChange)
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
                    val info =
                        ExerciseInfo(
                            previous = previous[lift.exerciseId],
                            lift = lift,
                            title = names[lift.exerciseId] ?: "Упражнение",
                            index = index,
                            last = index == workout.lifts.lastIndex,
                            active = active,
                        )
                    val edit = remember(lift.id, actions) { LiftActions(lift.id, actions) }
                    ExerciseCard(Modifier.animateItem(), drag, info, edit)
                }
                item("actions") { EditorButtons(workout, navigation) }
            }
        }
    }
}

@Composable
private fun WorkoutName(
    value: String,
    onChange: ((Workout) -> Workout) -> Unit,
) {
    OutlinedTextField(
        value = value,
        onValueChange = { name ->
            if (name.length <= 60) onChange { it.copy(name = name) }
        },
        label = { Text("Название тренировки") },
        singleLine = true,
        isError = value.isBlank(),
        modifier = Modifier.fillMaxWidth().textInput().testTag("workoutName"),
    )
}

@Composable
private fun EditorButtons(
    workout: Workout,
    navigation: EditorNavigation,
) {
    val active = workout.startedAt != null
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        FilledTonalButton(
            onClick = navigation.onAddExercise,
            modifier = Modifier.fillMaxWidth().testTag("addExercise"),
        ) { Text("Добавить упражнение") }
        if (!active) {
            OutlinedButton(
                onClick = navigation.onSaveTemplate,
                enabled = workout.lifts.isNotEmpty() && workout.name.isNotBlank(),
                modifier = Modifier.fillMaxWidth().testTag("saveTemplate"),
            ) { Text("Сохранить как шаблон") }
        }
        TextButton(onClick = navigation.onDiscard) {
            Text(
                if (active) "Отменить тренировку" else "Удалить план",
                color = MaterialTheme.colorScheme.error,
            )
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
        WorkoutButton(workout, onStart, onFinish)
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
                    remember(workout.lifts, workout.restSetId) {
                        workout.lifts
                            .find { lift ->
                                lift.sets.any { it.id == workout.restSetId }
                            }?.restSeconds ?: 0
                    }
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
private fun WorkoutButton(
    workout: Workout,
    onStart: () -> Unit,
    onFinish: () -> Unit,
) {
    val start = workout.startedAt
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
