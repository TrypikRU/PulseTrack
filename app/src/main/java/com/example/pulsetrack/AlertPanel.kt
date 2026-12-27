package com.example.pulsetrack

import android.Manifest
import android.app.TimePickerDialog
import android.content.Intent
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import java.time.DayOfWeek
import java.time.LocalTime
import java.time.format.TextStyle
import java.util.Locale

@Composable
internal fun AlertPanel() {
    val context = LocalContext.current
    var plan by remember { mutableStateOf(context.reminderPlan()) }
    var enabled by remember { mutableStateOf(context.alertManager.areNotificationsEnabled()) }
    fun save(updated: ReminderPlan) {
        plan = updated
        context.saveReminderPlan(updated)
    }
    fun updatePermission() {
        enabled = context.alertManager.areNotificationsEnabled()
        AlertScheduler.refresh(context)
    }
    val request = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        updatePermission()
    }
    LifecycleResumeEffect(context) {
        updatePermission()
        onPauseOrDispose { }
    }
    HorizontalDivider()
    Text("Уведомления", style = MaterialTheme.typography.titleLarge)
    if (!enabled) {
        Text("Уведомления выключены в Android. Расписание сохранится, но сигналов не будет.")
        Button({ request.launch(Manifest.permission.POST_NOTIFICATIONS) }) {
            Text("Разрешить уведомления")
        }
    }
    Text("Дни тренировок", style = MaterialTheme.typography.titleMedium)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        DayOfWeek.entries.forEach { day ->
            val selected = day in plan.days
            FilterChip(selected, {
                save(plan.copy(days = if (selected) plan.days - day else plan.days + day))
            }, label = { Text(day.getDisplayName(TextStyle.SHORT, Locale.forLanguageTag("ru"))) })
        }
    }
    OutlinedButton({
        TimePickerDialog(context, { _, hour, minute -> save(plan.copy(time = LocalTime.of(hour, minute))) },
            plan.time.hour, plan.time.minute, true).show()
    }) { Text("Время напоминания · ${plan.time}") }
    if (plan.days.isEmpty()) Text("Выберите дни недели, чтобы включить напоминания.")
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text("Сигнал в конце отдыха", Modifier.weight(1f))
        Switch(checked = plan.rest, onCheckedChange = { save(plan.copy(rest = it)) })
    }
    Text("В режиме энергосбережения Android может задержать сигнал.",
        style = MaterialTheme.typography.bodyMedium)
    TextButton({
        context.startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
            .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName))
    }) { Text("Настроить каналы в Android") }
}
