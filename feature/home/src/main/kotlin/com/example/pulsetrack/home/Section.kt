package com.example.pulsetrack.home

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.unit.dp

private const val ICON_SIZE = 24

enum class Section(
    val label: String,
    val icon: ImageVector,
) {
    Overview(
        "Обзор",
        sectionIcon("Pulse", "M2 13H7L10 4L14 20L17 11L19 13H22"),
    ),
    Workouts(
        "Тренировки",
        sectionIcon(
            "Dumbbell",
            "M2 14L10 22M4 10L14 20M10 4L20 14M14 2L22 10" +
                "M4 16L7 13M8 20L11 17M13 7L16 4M17 11L20 8M9 15L15 9",
        ),
    ),
    Statistics(
        "Статистика",
        sectionIcon("Bars", "M4 19V13M9.3 19V8M14.7 19V11M20 19V4"),
    ),
    Settings(
        "Настройки",
        sectionIcon(
            "Sliders",
            "M3 7H6M12 7H21M3 17H12M18 17H21" +
                "M6 7a3 3 0 1 0 6 0a3 3 0 1 0 -6 0" +
                "M12 17a3 3 0 1 0 6 0a3 3 0 1 0 -6 0",
        ),
    ),
}

private fun sectionIcon(
    name: String,
    path: String,
): ImageVector =
    ImageVector
        .Builder(name, ICON_SIZE.dp, ICON_SIZE.dp, ICON_SIZE.toFloat(), ICON_SIZE.toFloat())
        .addPath(
            pathData = PathParser().parsePathString(path).toNodes(),
            stroke = SolidColor(Color.Black),
            strokeLineWidth = 2f,
            strokeLineCap = StrokeCap.Round,
            strokeLineJoin = StrokeJoin.Round,
        ).build()
