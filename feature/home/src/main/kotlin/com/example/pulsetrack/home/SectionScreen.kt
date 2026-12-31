package com.example.pulsetrack.home

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp

@Composable
fun SectionScreen(
    section: Section,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    val typography = MaterialTheme.typography
    val (title, description) = emptyMessage(section)
    key(section) {
        Column(
            modifier =
                modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 24.dp, vertical = 20.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Column(Modifier.widthIn(max = 600.dp).fillMaxWidth()) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(Section.Overview.icon, contentDescription = null, tint = colors.primary)
                    Text(
                        "PulseTrack",
                        style = typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = colors.primary,
                    )
                }
                Spacer(Modifier.height(8.dp))
                Text(
                    section.label,
                    modifier = Modifier.semantics { heading() },
                    style = typography.headlineLarge,
                    color = colors.onSurface,
                )
            }
            Spacer(Modifier.weight(1f))
            TrackArtwork(section)
            Spacer(Modifier.height(20.dp))
            Text(
                title,
                style = typography.headlineSmall,
                textAlign = TextAlign.Center,
                color = colors.onSurface,
            )
            Spacer(Modifier.height(8.dp))
            Text(
                description,
                modifier = Modifier.widthIn(max = 320.dp),
                style = typography.bodyLarge,
                textAlign = TextAlign.Center,
                color = colors.onSurfaceVariant,
            )
            Spacer(Modifier.weight(1.6f))
        }
    }
}

private fun emptyMessage(section: Section) =
    when (section) {
        Section.Overview ->
            "Пока нет активности" to
                "После первой тренировки здесь появится сводка за неделю."
        Section.Workouts ->
            "Тренировок пока нет" to
                "Здесь будут храниться ваши тренировки, упражнения и подходы."
        Section.Statistics ->
            "Пока мало данных" to
                "Когда появятся записи тренировок, вы сможете сравнивать нагрузку по неделям."
        Section.Settings ->
            "Системная тема" to
                "PulseTrack использует светлую или тёмную тему в зависимости от настроек телефона."
    }

@Composable
private fun TrackArtwork(section: Section) {
    val colors = MaterialTheme.colorScheme
    Box(
        modifier = Modifier.widthIn(max = 300.dp).fillMaxWidth().aspectRatio(1.5f),
        contentAlignment = Alignment.Center,
    ) {
        Canvas(Modifier.fillMaxSize()) {
            scale(size.width / 300f, pivot = Offset.Zero) {
                val origin = Offset(150f, 100f)
                rotate(-16f, pivot = origin) {
                    for (lane in 0..3) {
                        val radius = 52f + lane * 10f
                        drawRoundRect(
                            color = colors.primary.copy(alpha = 0.13f + lane * 0.04f),
                            topLeft = Offset(92f - radius, 100f - radius),
                            size = Size(116f + radius * 2, radius * 2),
                            cornerRadius = CornerRadius(radius),
                            style = Stroke(width = 2f),
                        )
                    }
                    drawArc(
                        colors.primary,
                        105f,
                        104f,
                        false,
                        Offset(20f, 28f),
                        Size(144f, 144f),
                        style = Stroke(7f, cap = StrokeCap.Round),
                    )
                    drawArc(
                        colors.secondary,
                        -60f,
                        98f,
                        false,
                        Offset(146f, 38f),
                        Size(124f, 124f),
                        style = Stroke(7f, cap = StrokeCap.Round),
                    )
                    drawCircle(colors.tertiary, 6f, Offset(198f, 182f))
                    drawCircle(colors.secondary, 4f, Offset(99f, 18f))
                }
                drawCircle(colors.primaryContainer, 48f, origin)
                drawCircle(colors.primary, 40f, origin)
            }
        }
        Icon(
            section.icon,
            contentDescription = null,
            modifier = Modifier.fillMaxWidth(0.15f).aspectRatio(1f),
            tint = colors.onPrimary,
        )
    }
}
