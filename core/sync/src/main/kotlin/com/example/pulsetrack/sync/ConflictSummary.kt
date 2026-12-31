package com.example.pulsetrack.sync

import com.example.pulsetrack.workout.Exercise
import com.example.pulsetrack.workout.Workout
import com.example.pulsetrack.workout.weightText

fun describeVersion(
    kind: String,
    payload: String?,
    names: Map<String, String>,
): String {
    if (payload == null) return "Удалено"
    return try {
        if (kind == "exercise") {
            val item = wire.decodeFromString<Exercise>(payload)
            listOf(
                item.name,
                item.muscle,
                item.equipment,
                if (item.favorite) "В избранном" else "Без отметки",
            ).joinToString(" · ")
        } else {
            val item = wire.decodeFromString<Workout>(payload)
            buildString {
                append(item.name)
                item.lifts.forEach {
                    appendLine()
                    append(names[it.exerciseId] ?: "Упражнение")
                    append(" · отдых ${it.restSeconds} с\n")
                    append(
                        it.sets.joinToString(" · ") { entry ->
                            "${entry.reps} × ${weightText(entry.kg)} кг" + if (entry.done) " ✓" else ""
                        },
                    )
                }
            }
        }
    } catch (_: IllegalArgumentException) {
        "Не удалось прочитать запись"
    }
}
