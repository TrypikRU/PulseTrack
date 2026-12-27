package com.example.pulsetrack.wear

import com.example.pulsetrack.watch.Frame
import com.example.pulsetrack.workout.*
import kotlinx.serialization.Serializable
import java.util.UUID

@Serializable
internal data class Journal(
    val workout: Workout? = null,
    val names: Map<String, String> = emptyMap(),
    val standalone: Boolean = false,
    val queue: List<WatchCommand> = emptyList(),
    val buffer: List<WatchPoint> = emptyList(),
    val last: WatchPoint? = null,
    val count: Int = 0,
    val sum: Long = 0,
    val maximum: Int? = null,
    val warning: String? = null,
) {
    fun start(now: Long): Journal {
        if (workout?.startedAt != null || workout?.totalSets == 0 || workout?.name?.isBlank() == true) return this
        val draft = workout ?: Workout(name = "Приседания",
            lifts = listOf(Lift(exerciseId = "squat", sets = List(3) { LiftSet() })))
        val active = draft.copy(startedAt = now)
        return copy(workout = active, standalone = workout == null, warning = null,
            names = if (workout == null) mapOf("squat" to draft.name) else names)
            .append(WatchAction.START, now, snapshot = active)
    }

    fun complete(id: String, now: Long): Journal {
        val active = workout ?: return this
        if (active.startedAt == null || active.finishedAt != null ||
            active.lifts.none { lift -> lift.sets.any { it.id == id && !it.done } }) return this
        return copy(workout = active.toggleSet(id, now)).append(WatchAction.COMPLETE, now, id)
    }

    fun skip(setId: String?, now: Long): Journal {
        if (setId == null || workout?.restSetId != setId) return this
        return copy(workout = workout.copy(restUntil = null, restSetId = null))
            .append(WatchAction.SKIP, now, setId)
    }

    fun finish(now: Long): Journal {
        val active = workout ?: return this
        if (active.startedAt == null || active.finishedAt != null || active.completedSets == 0) return this
        val finished = active.finishAt(now)
        return flush().copy(workout = finished).append(WatchAction.FINISH, now, snapshot = finished)
    }

    fun sample(id: String, point: WatchPoint): Journal {
        if (workout?.id != id || workout.finishedAt != null || point.time < (workout.startedAt ?: return this)
            || point.time <= (last?.time ?: 0) || point.bpm !in 1..300) return this
        val next = copy(last = point, count = count + 1, sum = sum + point.bpm,
            maximum = maxOf(maximum ?: 0, point.bpm), buffer = buffer + point)
        return if (next.buffer.size >= 15 || next.count == 1) next.flush() else next
    }

    private fun flush(): Journal {
        val time = buffer.lastOrNull()?.time ?: return this
        return append(WatchAction.PULSE, time, points = buffer).copy(buffer = emptyList())
    }

    private fun append(action: WatchAction, now: Long, setId: String? = null,
        snapshot: Workout? = null, points: List<WatchPoint> = emptyList()): Journal =
        copy(queue = queue + WatchCommand(UUID.randomUUID().toString(), requireNotNull(workout).id,
            action, now, setId, points, snapshot, standalone))

    fun receive(frame: Frame): Journal {
        val ack = frame.receipt?.takeIf { it.id == queue.firstOrNull()?.id }
        val next = if (ack == null) this else copy(queue = queue.drop(1), warning = ack.warning ?: warning)
        val current = frame.plan.current
        // Never roll back unconfirmed actions with a cached phone snapshot.
        if (next.queue.any { it.action != WatchAction.PULSE } || workout?.finishedAt != null) return next
        if (workout != null && workout.startedAt != null && current?.id != workout.id) {
            val end = frame.plan.latest?.takeIf { it.id == workout.id }
            if (end != null) return next.flush().copy(workout = end)
            if (standalone) return next
            return Journal(current, frame.plan.names, queue = next.queue,
                warning = next.warning ?: "Тренировка изменена на телефоне")
        }
        if (workout?.id != current?.id) {
            return Journal(current, frame.plan.names, queue = next.queue, warning = next.warning)
        }
        return next.copy(workout = current, names = frame.plan.names, standalone = false)
    }
}
