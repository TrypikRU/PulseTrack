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
                for (lift in item.lifts) {
                    appendLine()
                    append(names[lift.exerciseId] ?: "Упражнение")
                    append(" · отдых ${lift.restSeconds} с\n")
                    append(
                        lift.sets.joinToString(" · ") {
                            "${it.reps} × ${weightText(it.kg)} кг" + if (it.done) " ✓" else ""
                        },
                    )
                }
            }
        }
    } catch (_: IllegalArgumentException) {
        "Не удалось прочитать запись"
    }
}
