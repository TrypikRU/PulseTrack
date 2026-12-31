package com.example.pulsetrack.workout.ui

import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import com.example.pulsetrack.workout.TrainingData
import com.example.pulsetrack.workout.Workout
import com.example.pulsetrack.workout.completedSets
import com.example.pulsetrack.workout.totalSets

internal enum class Prompt { Finish, Discard, Template, Delete }

internal fun WorkoutViewModel.confirm(
    ask: Prompt,
    selected: String,
    title: String,
) {
    when (ask) {
        Prompt.Finish, Prompt.Discard -> close(ask == Prompt.Finish)
        Prompt.Template -> writes.saveTemplate(title)
        Prompt.Delete -> writes.deleteTemplate(selected)
    }
}

private fun Prompt.action(replace: Boolean) =
    when (this) {
        Prompt.Finish -> "Завершить"
        Prompt.Template -> if (replace) "Обновить" else "Сохранить"
        else -> "Удалить"
    }

@Composable
internal fun TrainingPrompt(
    ask: Prompt,
    data: TrainingData,
    plan: Workout?,
    dismiss: () -> Unit,
    confirm: (String) -> Unit,
) {
    val current = data.current
    var title by rememberSaveable(ask) { mutableStateOf(current?.name.orEmpty()) }
    val name = title.trim()
    val replace = ask == Prompt.Template && data.templates.any { it.name.equals(name, ignoreCase = true) }
    val action = ask.action(replace)
    AlertDialog(
        modifier = Modifier.dismissKeyboardOnTap(),
        onDismissRequest = dismiss,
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
                onClick = { confirm(title) },
                enabled = ask != Prompt.Template || title.isNotBlank(),
                modifier = Modifier.testTag("confirmWorkout"),
            ) { Text(action) }
        },
        dismissButton = { TextButton(dismiss) { Text("Отмена") } },
    )
}
