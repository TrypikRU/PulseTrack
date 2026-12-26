package com.example.pulsetrack.workout.ui

import android.content.Context
import androidx.core.content.edit
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp

internal data class Profile(val name: String, val workouts: Int, val minutes: Int, val kg: Int)

private fun Context.preferences() = getSharedPreferences("training-goals", Context.MODE_PRIVATE)

@Composable
internal fun profile(): Profile {
    val prefs = LocalContext.current.preferences()
    return Profile(prefs.getString("name", "").orEmpty(), prefs.getInt("workouts", 3),
        prefs.getInt("minutes", 120), prefs.getInt("kg", 5000))
}

@Composable
fun ProfileSettings(modifier: Modifier, syncPanel: @Composable () -> Unit = {}) {
    val initial = profile()
    var previous by remember { mutableStateOf(initial) }
    val prefs = LocalContext.current.preferences()
    val focus = LocalFocusManager.current
    var name by rememberSaveable { mutableStateOf(previous.name) }
    var workouts by rememberSaveable { mutableStateOf(previous.workouts.toString()) }
    var minutes by rememberSaveable { mutableStateOf(previous.minutes.toString()) }
    var kg by rememberSaveable { mutableStateOf(previous.kg.toString()) }
    val valid = listOf(workouts, minutes, kg).all { (it.toIntOrNull() ?: 0) > 0 }
    val changed = previous != Profile(name, workouts.toIntOrNull() ?: 0, minutes.toIntOrNull() ?: 0,
        kg.toIntOrNull() ?: 0)
    Box(modifier.fillMaxSize(), contentAlignment = androidx.compose.ui.Alignment.TopCenter) {
        Column(Modifier.widthIn(max = 600.dp).fillMaxWidth().imePadding()
            .verticalScroll(rememberScrollState()).padding(20.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Text("Настройки", style = MaterialTheme.typography.headlineLarge)
            OutlinedTextField(name, { name = it.take(32) }, Modifier.fillMaxWidth().textInput().testTag("profileName"),
                singleLine = true, label = { Text("Имя для приветствия") })
            Heading("Цели на неделю")
            Hint("Три кольца на экране «Обзор» показывают прогресс по этим целям.")
            Goal("Тренировки", workouts, 3) { workouts = it }
            Goal("Время тренировок, мин", minutes, 5) { minutes = it }
            Goal("Объём, кг", kg, 8) { kg = it }
            Button({
                focus.clearFocus()
                name = name.trim()
                prefs.edit {
                    putString("name", name)
                    putInt("workouts", workouts.toInt())
                    putInt("minutes", minutes.toInt())
                    putInt("kg", kg.toInt())
                }
                workouts = workouts.toInt().toString()
                minutes = minutes.toInt().toString()
                kg = kg.toInt().toString()
                previous = Profile(name, workouts.toInt(), minutes.toInt(), kg.toInt())
            }, Modifier.fillMaxWidth().testTag("saveProfile"), enabled = valid && changed) {
                Text(if (changed) "Сохранить" else "Сохранено")
            }
            HorizontalDivider()
            Heading("Системная тема")
            Hint("Цветовая схема меняется вместе с настройками телефона.")
            syncPanel()
        }
    }
}

@Composable
private fun Goal(label: String, value: String, length: Int, edit: (String) -> Unit) {
    OutlinedTextField(value, { if (it.length <= length && it.all { c -> c in '0'..'9' }) edit(it) },
        Modifier.fillMaxWidth().textInput(), label = { Text(label) }, singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
        isError = (value.toIntOrNull() ?: 0) <= 0)
}
