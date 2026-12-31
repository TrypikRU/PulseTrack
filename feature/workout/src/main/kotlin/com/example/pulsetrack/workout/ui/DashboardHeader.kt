package com.example.pulsetrack.workout.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.pulsetrack.workout.TrainingData
import com.example.pulsetrack.workout.completedSets
import com.example.pulsetrack.workout.totalSets

@Composable
internal fun DashboardHeader(
    user: Profile,
    data: TrainingData,
    open: () -> Unit,
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text("PulseTrack", color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold)
            Text(
                if (user.name.isBlank()) "Обзор" else "Привет, ${user.name}!",
                style = MaterialTheme.typography.headlineLarge,
            )
        }
        Box(
            Modifier.size(44.dp).background(MaterialTheme.colorScheme.secondaryContainer, CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                user.name
                    .take(1)
                    .uppercase()
                    .ifEmpty { "PT" },
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSecondaryContainer,
            )
        }
    }
    data.current?.let {
        Card(
            open,
            Modifier.fillMaxWidth(),
            colors =
                CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer),
        ) {
            Column(Modifier.padding(16.dp)) {
                Text(if (it.startedAt == null) "План тренировки" else "Сейчас на тренировке")
                Text(it.name.ifBlank { "Без названия" }, style = MaterialTheme.typography.titleLarge)
                Text("${it.completedSets} из ${it.totalSets} подх.   ·   Продолжить  →")
            }
        }
    }
}
