package com.example.pulsetrack.wear

import com.example.pulsetrack.watch.Frame
import com.example.pulsetrack.workout.PhonePlan
import com.example.pulsetrack.workout.WatchPoint
import com.example.pulsetrack.workout.WatchReceipt
import com.example.pulsetrack.workout.Workout
import com.example.pulsetrack.workout.completedSets
import com.example.pulsetrack.workout.finishAt
import com.example.pulsetrack.workout.toggleSet
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class JournalTest {
    @Test fun onlyActiveSessionAcceptsMeasurementsAndSetActions() {
        val started = Journal().start(1000)
        val workout = requireNotNull(started.workout)
        val sets = workout.lifts.single().sets
        val draft = Journal(workout.copy(startedAt = null))
        val point = WatchPoint(1000, 100)
        assertEquals(draft, draft.complete(sets.first().id, 1100).sample(workout.id, point))
        assertEquals(started, started.sample("another", point))
        assertEquals(started, started.sample(workout.id, WatchPoint(999, 100)))
        assertEquals(started, started.finish(1100))
        val measured = started.sample(workout.id, point)
        assertEquals(point, measured.last)
        val finished = measured.complete(sets.first().id, 1100).finish(1200)
        assertEquals(finished, finished.sample(workout.id, WatchPoint(1300, 110)))
        assertEquals(finished, finished.complete(sets.last().id, 1400).finish(1500))
    }

    @Test fun offlineRestartDrainsOnlyMatchingHead() {
        val start = Journal().start(1000)
        val set =
            start.workout!!
                .lifts
                .single()
                .sets
                .first()
                .id
        val offline = start.complete(set, 1100).complete(set, 1200).skip(set, 1300)
        val restored = Json.decodeFromString<Journal>(Json.encodeToString(offline))
        assertEquals(offline, restored)
        assertEquals(3, restored.queue.size)
        assertEquals(1, restored.workout!!.completedSets)
        assertNull(restored.workout.restUntil)
        val wrong = Frame(PhonePlan(), WatchReceipt(restored.queue.last().id))
        assertEquals(restored, restored.receive(wrong))
        val ack = Frame(PhonePlan(start.workout), WatchReceipt(restored.queue.first().id))
        val after = restored.receive(ack).receive(ack)
        assertEquals(restored.queue.drop(1), after.queue)
        assertEquals(restored.workout, after.workout)
    }

    @Test fun phoneFinishesWhileCollecting() {
        val active = Journal().start(1000).workout!!
        val id =
            active.lifts
                .single()
                .sets
                .first()
                .id
        val finished = active.toggleSet(id, 1200).finishAt(2000)
        val watch =
            Journal(active)
                .sample(active.id, WatchPoint(1100, 100))
                .sample(active.id, WatchPoint(1100, 200))
                .sample(active.id, WatchPoint(1500, 120))
        val end = watch.receive(Frame(PhonePlan(latest = finished)))
        assertEquals(finished, end.workout)
        assertEquals(120, end.maximum)
        assertEquals(220L, end.sum)
        assertEquals(2, end.queue.flatMap { it.samples }.size)
        assertTrue(end.buffer.isEmpty())
    }

    @Test fun pendingStandaloneSurvivesDifferentPlan() {
        val local = Journal().start(1000)
        val conflict = Frame(PhonePlan(Workout(name = "Другой план")), WatchReceipt(local.queue.first().id, "Конфликт"))
        val accepted = local.receive(conflict)
        assertEquals(local.workout, accepted.workout)
        assertEquals("Конфликт", accepted.warning)
        val id =
            local.workout!!
                .lifts
                .single()
                .sets
                .first()
                .id
        val end = accepted.complete(id, 1500).finish(2000)
        assertEquals(end.workout, end.queue.last().snapshot)
        assertTrue(end.queue.last().standalone)
    }
}
