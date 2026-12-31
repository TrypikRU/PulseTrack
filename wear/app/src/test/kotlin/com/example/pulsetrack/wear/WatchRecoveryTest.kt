package com.example.pulsetrack.wear

import com.example.pulsetrack.watch.Frame
import com.example.pulsetrack.workout.PhonePlan
import com.example.pulsetrack.workout.WatchPoint
import com.example.pulsetrack.workout.WatchReceipt
import com.example.pulsetrack.workout.Workout
import com.example.pulsetrack.workout.finishAt
import com.example.pulsetrack.workout.toggleSet
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WatchRecoveryTest {
    private val active = requireNotNull(Journal().start(1000).workout)
    private val sets = active.lifts.single().sets
    private val setId = sets.first().id
    private val later = Workout(name = "B", startedAt = 3000, finishedAt = 4000)

    private fun Journal.restart() = Json.decodeFromString<Journal>(Json.encodeToString(this))

    @Test
    fun replacingAnOlderSessionRetainsEachSampleOnceAfterRestart() {
        for (size in listOf(1, 14)) {
            val points = List(size + 1) { WatchPoint(1100L + it, 100 + it) }
            val watch = points.fold(Journal(active)) { journal, point -> journal.sample(active.id, point) }
            val replacement = Workout(name = "C")
            val plan = PhonePlan(current = replacement, latest = later)
            val frame = Frame(plan)
            val switched = watch.restart().receive(frame).restart()
            assertEquals(replacement, switched.workout)
            assertTrue(switched.buffer.isEmpty())
            assertNull(switched.last)
            assertEquals(0, switched.count)
            assertEquals(points, switched.queue.flatMap { it.samples })
            assertTrue(switched.queue.all { it.workoutId == active.id })
            assertEquals(switched, switched.receive(frame))
            val ack = Frame(plan, WatchReceipt(switched.queue.first().id))
            val remaining = switched.receive(ack).restart().receive(ack)
            assertEquals(points.drop(1), remaining.queue.single().samples)
            assertTrue(remaining.receive(Frame(plan, WatchReceipt(remaining.queue.single().id))).queue.isEmpty())
        }
    }

    @Test
    fun finalSampleSurvivesSimultaneousReceiptAndPlanChange() {
        val tail = WatchPoint(1400, 115)
        val watch = Journal(active).sample(active.id, WatchPoint(1200, 100)).sample(active.id, tail)
        val frame = Frame(PhonePlan(latest = later), WatchReceipt(watch.queue.single().id))
        val next = watch.receive(frame).restart()
        assertNull(next.workout)
        assertEquals(active.id, next.queue.single().workoutId)
        assertEquals(listOf(tail), next.queue.single().samples)
        val cancelled = WatchReceipt(next.queue.single().id, "Отменено")
        val result = next.receive(Frame(frame.plan, cancelled))
        assertTrue(result.queue.isEmpty())
        assertEquals(cancelled.warning, result.warning)
    }

    @Test
    fun finishConflictStaysVisibleUntilSummaryDismissal() {
        val first = active.toggleSet(setId, 1200)
        val phone = first.toggleSet(sets[1].id, 1300).finishAt(1700)
        val watch = Journal(first).finish(1600)
        val warning = "Подходы отличаются"
        val receipt = WatchReceipt(watch.queue.single().id, warning)
        val frame = Frame(PhonePlan(latest = phone), receipt)
        val result = watch.receive(frame).restart().receive(frame)
        assertTrue(result.queue.isEmpty())
        assertEquals(warning, result.warning)
        assertEquals(watch.workout, result.workout)
        assertNull(result.dismiss().warning)
        assertEquals(watch.queue, watch.dismiss().queue)
        assertEquals(warning, watch.dismiss().receive(frame).warning)
    }
}
