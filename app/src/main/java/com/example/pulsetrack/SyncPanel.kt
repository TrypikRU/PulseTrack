package com.example.pulsetrack

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.clearText
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedSecureTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.pulsetrack.sync.Issue
import com.example.pulsetrack.sync.SyncEngine
import com.example.pulsetrack.sync.SyncStatus
import com.example.pulsetrack.sync.describeVersion
import com.example.pulsetrack.workout.QueueState
import com.example.pulsetrack.workout.ui.textInput
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

private const val SERVER_HINT =
    "После входа упражнения, избранное, шаблоны и история будут доступны на локальном сервере через USB. " +
        "Текущая тренировка останется на телефоне."

@Composable
internal fun SyncPanel(
    engine: SyncEngine,
    names: Map<String, String>,
) {
    val model = viewModel { SyncModel(engine) }
    val status by model.status.collectAsStateWithLifecycle()
    val queue by model.queue.collectAsStateWithLifecycle(QueueState())
    HorizontalDivider()
    Text("Синхронизация", style = MaterialTheme.typography.titleLarge)
    Text(status.summary(queue))
    if (status.busy) LinearProgressIndicator(Modifier.fillMaxWidth())
    Text(queue.details(), style = MaterialTheme.typography.bodyMedium)
    status.issue?.let { Text(it.message(), color = MaterialTheme.colorScheme.error) }
    if (!status.connected) {
        val password = remember { TextFieldState() }
        LifecycleEventEffect(Lifecycle.Event.ON_STOP) { password.clearText() }
        Text(
            SERVER_HINT,
            style = MaterialTheme.typography.bodyMedium,
        )
        OutlinedSecureTextField(
            password,
            Modifier.fillMaxWidth().textInput(),
            label = { Text("Пароль сервера") },
            enabled = !status.busy,
        )
        Button({
            model.connect(password.text.toString())
            password.clearText()
        }, Modifier.fillMaxWidth(), enabled = !status.busy && password.text.isNotBlank()) {
            Text("Подключить сервер")
        }
    } else {
        Button({ model.sync() }, Modifier.fillMaxWidth(), enabled = !status.busy) {
            Text("Синхронизировать сейчас")
        }
        TextButton({ model.disconnect() }, enabled = !status.busy) { Text("Отключить синхронизацию") }
        queue.conflicts.forEach { conflict ->
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        when (conflict.kind) {
                            "exercise" -> "Упражнение"
                            "template" -> "Шаблон"
                            else -> "Тренировка"
                        },
                        style = MaterialTheme.typography.titleMedium,
                    )
                    Text("Выбранная версия заменит другую на всех устройствах.")
                    for (local in listOf(true, false)) {
                        val version = if (local) conflict.local else conflict.remote
                        Text(if (local) "На телефоне" else "На сервере", style = MaterialTheme.typography.labelLarge)
                        Text(remember(conflict, local, names) { describeVersion(conflict.kind, version, names) })
                        OutlinedButton({ model.resolve(conflict, local) }, enabled = !status.busy) {
                            Text(if (local) "Оставить с телефона" else "Принять с сервера")
                        }
                    }
                }
            }
        }
    }
}

private fun SyncStatus.summary(queue: QueueState) =
    when {
        busy -> "Обмен с сервером…"
        !connected -> "Работа на телефоне"
        queue.conflicts.isNotEmpty() -> "Выберите версию спорных записей"
        queue.deferredDownloads > 0 || queue.deferredUploads > 0 -> "Часть записей отложена"
        queue.pending > 0 -> "Есть изменения для отправки"
        else -> "Синхронизация включена"
    }

private fun QueueState.details(): String {
    val last =
        lastSuccess?.let {
            Instant
                .ofEpochMilli(
                    it,
                ).atZone(ZoneId.systemDefault())
                .format(DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm"))
        } ?: "ещё не было"
    return buildString {
        append("В очереди — $pending   ·   Конфликтов — ${conflicts.size}\nПоследний обмен — $last")
        if (deferredDownloads > 0 || deferredUploads > 0) {
            append("\nНе удалось загрузить — $deferredDownloads, отправить — $deferredUploads. ")
            append("Проверьте упражнения и шаблоны. При следующем обмене приложение повторит попытку.")
        }
    }
}

private fun Issue.message() =
    when (this) {
        Issue.Network -> "Нет связи. Проверьте запуск сервера и подключение USB."
        Issue.Server -> "Сервер временно недоступен. Повторите позже."
        Issue.Login -> "Проверьте пароль и войдите снова."
        Issue.OtherAccount -> "База привязана к другому серверу. Подключите исходный сервер."
        Issue.InvalidResponse -> "Не удалось прочитать ответ сервера."
        Issue.Rejected -> "Сервер отклонил изменение. Проверьте версии приложения и сервера."
        Issue.Storage -> "Не удалось обработать запись. Изменения сохранены в очереди."
        Issue.Changed -> "Запись изменилась. Сравните версии ещё раз."
    }
