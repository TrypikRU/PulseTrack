package com.example.pulsetrack.workout.ui

internal enum class Metric(
    val title: String,
    val unit: String,
    val value: (Totals) -> Double,
) {
    Volume("Объём", "кг", { it.kg }),
    Weight("Макс. вес", "кг", { it.peak }),
    Reps("Повторения", "повт.", { it.reps.toDouble() }),
    Frequency("Тренировки", "трен.", { it.sessions.toDouble() }),
}
