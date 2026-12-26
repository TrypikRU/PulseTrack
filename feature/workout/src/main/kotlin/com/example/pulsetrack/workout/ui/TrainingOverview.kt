package com.example.pulsetrack.workout.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.pulsetrack.workout.*

@Composable
fun TrainingOverview(data: TrainingData, statistics: Boolean, modifier: Modifier, open: () -> Unit) {
    Column(modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Column(Modifier.widthIn(max = 600.dp).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Text("PulseTrack", color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold)
            Text(if (statistics) "Статистика" else "Обзор", style = MaterialTheme.typography.headlineLarge)
            if (!statistics) data.current?.let {
                Heading(if (it.startedAt == null) "План тренировки" else "Сейчас на тренировке")
                SessionCard(it, open)
            }
            if (data.history.isNotEmpty()) {
                Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.primaryContainer)) {
                    Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("За всё время", style = MaterialTheme.typography.titleMedium)
                        Text("${weightText(data.history.sumOf { it.volumeHundredths } / 100.0)} кг",
                            style = MaterialTheme.typography.headlineLarge)
                        Text("Тренировки: ${data.history.size}   ·   Подходы: ${data.history.sumOf { it.completedSets }}")
                    }
                }
                Heading("Последняя тренировка")
                SessionCard(data.history.first(), open)
            }
            Button(open, Modifier.fillMaxWidth()) { Text("К тренировкам") }
        }
    }
}
