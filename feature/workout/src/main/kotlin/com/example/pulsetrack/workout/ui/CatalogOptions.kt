package com.example.pulsetrack.workout.ui

import com.example.pulsetrack.workout.Exercise

internal class CatalogOptions(
    val exercises: List<Exercise>,
) {
    val muscles = (exercises.map { it.muscle } + "Другое").distinct().sorted()
    val equipment = (exercises.map { it.equipment } + "Другое").distinct().sorted()
}
