package com.example.pulsetrack.wear

import com.example.pulsetrack.watch.Frame
import com.example.pulsetrack.workout.Lift
import com.example.pulsetrack.workout.LiftSet
import com.example.pulsetrack.workout.MAX_BPM
import com.example.pulsetrack.workout.PhonePlan
import com.example.pulsetrack.workout.WatchAction
import com.example.pulsetrack.workout.WatchCommand
import com.example.pulsetrack.workout.WatchPoint
import com.example.pulsetrack.workout.Workout
import com.example.pulsetrack.workout.completedSets
import com.example.pulsetrack.workout.finishAt
import com.example.pulsetrack.workout.toggleSet
import com.example.pulsetrack.workout.totalSets
import kotlinx.serialization.Serializable
import java.util.UUID

private const val DEFAULT_SET_COUNT = 3
private const val PULSE_BATCH_SIZE = 15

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
        val draft =
            workout ?: Workout(
                name = "Приседания",
                lifts = listOf(Lift(exerciseId = "squat", sets = List(DEFAULT_SET_COUNT) { LiftSet() })),
            )
        val active = draft.copy(startedAt = now)
        return copy(
            workout = active,
            standalone = workout == null,
            warning = null,
            names = if (workout == null) mapOf("squat" to draft.name) else names,
        ).append(WatchAction.START, now, snapshot = active)
    }

    fun complete(
        id: String,
        now: Long,
    ): Journal {
        val active = workout ?: return this
        if (active.startedAt == null ||
            active.finishedAt != null ||
            active.lifts.none { lift -> lift.sets.any { it.id == id && !it.done } }
        ) {
            return this
        }
        return copy(workout = active.toggleSet(id, now)).append(WatchAction.COMPLETE, now, id)
    }

    fun skip(
        setId: String?,
        now: Long,
    ): Journal {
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

    fun sample(
        id: String,
        point: WatchPoint,
    ): Journal {
        if (workout?.id != id ||
            workout.finishedAt != null ||
            point.time < (workout.startedAt ?: return this) ||
            point.time <= (last?.time ?: 0) ||
            point.bpm !in 1..MAX_BPM
        ) {
            return this
        }
        val next =
            copy(
                last = point,
                count = count + 1,
                sum = sum + point.bpm,
                maximum = maxOf(maximum ?: 0, point.bpm),
                buffer = buffer + point,
            )
        return if (next.buffer.size >= PULSE_BATCH_SIZE || next.count == 1) next.flush() else next
    }

    private fun flush(): Journal {
        val time = buffer.lastOrNull()?.time ?: return this
        return append(WatchAction.PULSE, time, points = buffer).copy(buffer = emptyList())
    }

    private fun append(
        action: WatchAction,
        now: Long,
        setId: String? = null,
        snapshot: Workout? = null,
        points: List<WatchPoint> = emptyList(),
    ): Journal =
        copy(
            queue =
                queue +
                    WatchCommand(
                        UUID.randomUUID().toString(),
                        requireNotNull(workout).id,
                        action,
                        now,
                        setId,
                        points,
                        snapshot,
                        standalone,
                    ),
        )

    fun receive(frame: Frame): Journal {
        val ack = frame.receipt?.takeIf { it.id == queue.firstOrNull()?.id }
        val next = if (ack == null) this else copy(queue = queue.drop(1), warning = ack.warning ?: warning)
        // Never roll back unconfirmed actions with a cached phone snapshot.
        if (next.queue.any { it.action != WatchAction.PULSE } || workout?.finishedAt != null) return next
        return next.follow(frame.plan)
    }

    private fun follow(plan: PhonePlan): Journal {
        val current = plan.current
        return when {
            workout?.id == current?.id -> copy(workout = current, names = plan.names, standalone = false)
            workout?.startedAt == null -> Journal(current, plan.names, queue = queue, warning = warning)
            plan.latest?.id == workout.id -> flush().copy(workout = plan.latest)
            standalone -> this

            // The latest entry may be a later workout. Queue samples under the original ID
            // before switching plans. Only the phone knows whether that ID was canceled.
            else ->
                Journal(
                    current,
                    plan.names,
                    queue = flush().queue,
                    warning = warning ?: "Тренировка изменена на телефоне",
                )
        }
    }

    fun dismiss(): Journal {
        if (workout?.finishedAt == null) return this
        return Journal(queue = queue, warning = warning.takeIf { queue.isNotEmpty() })
    }
}
