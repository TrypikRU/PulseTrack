package com.example.pulsetrack.wear

import androidx.room.Room
import androidx.test.platform.app.InstrumentationRegistry
import com.example.pulsetrack.watch.Frame
import com.example.pulsetrack.workout.RoomWorkoutStore
import com.example.pulsetrack.workout.WatchPoint
import com.example.pulsetrack.workout.WearStore
import com.example.pulsetrack.workout.WorkoutDatabase
import com.example.pulsetrack.workout.finishAt
import com.example.pulsetrack.workout.toggleSet
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WearRecoveryTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val db = Room.inMemoryDatabaseBuilder(context, WorkoutDatabase::class.java).build()
    private val phone = RoomWorkoutStore(db)
    private val receiver = WearStore(db)
    private val active = requireNotNull(Journal().start(1000).workout)
    private val sets = active.lifts.single().sets

    @After
    fun closeDatabase() = db.close()

    @Test
    fun lateBatchesStayWithOriginalWorkoutAfterTwoFinishes() =
        runBlocking {
            phone.seed()
            phone.saveCurrent(active)
            var watch = Journal(active)
            val samples = List(30) { WatchPoint(1100L + it, 90 + it) }
            samples.forEach { watch = watch.sample(active.id, it) }
            assertEquals(14, watch.buffer.size)
            phone.finish(active.toggleSet(sets.first().id, 1200).finishAt(1300))
            val second = requireNotNull(Journal().start(1400).workout)
            phone.saveCurrent(second)
            phone.finish(
                second
                    .toggleSet(
                        second.lifts
                            .single()
                            .sets
                            .first()
                            .id,
                        1500,
                    ).finishAt(1600),
            )
            val third = requireNotNull(Journal().start(1700).workout)
            phone.saveCurrent(third)

            watch = watch.restored().receive(Frame(phone.watchPlan.first()))
            assertEquals(listOf(1, 15, 14), watch.queue.map { it.samples.size })
            val drained = watch.replay()
            assertEquals(third, drained.workout)
            assertEquals(samples, receiver.points(active.id).first())
            assertTrue(receiver.points(second.id).first().isEmpty())
            assertTrue(receiver.points(third.id).first().isEmpty())
            assertEquals(
                2,
                phone.data
                    .first()
                    .history.size,
            )
        }

    @Test
    fun conflictingFinishRetainsWarningAndOriginalHistory() =
        runBlocking {
            phone.seed()
            phone.saveCurrent(active)
            val common = active.toggleSet(sets.first().id, 1100)
            val watch = Journal(common).finish(1300)
            val archived = common.toggleSet(sets.last().id, 1200).finishAt(1400)
            phone.finish(archived)

            val result = watch.replay()
            assertTrue(result.warning.orEmpty().contains("Подходы отличаются"))
            assertEquals(
                archived,
                phone.data
                    .first()
                    .history
                    .single(),
            )
            assertNull(Journal(archived.copy(finishedAt = null)).finish(1500).replay().warning)
        }

    @Test
    fun cancellationBlocksPendingStandaloneSamplesAndFinish() =
        runBlocking {
            val started = Journal().start(1000)
            assertNull(receiver.accept(started.queue.single()).warning)
            val workout = requireNotNull(started.workout)
            val offline =
                started
                    .sample(workout.id, WatchPoint(1100, 100))
                    .complete(
                        workout.lifts
                            .single()
                            .sets
                            .first()
                            .id,
                        1200,
                    ).finish(1300)
            assertTrue(phone.replaceCurrent(workout, null))
            val result = offline.replay()
            assertTrue(result.warning.orEmpty().contains("отменена"))
            assertTrue(receiver.points(workout.id).first().isEmpty())
            assertTrue(
                phone.data
                    .first()
                    .history
                    .isEmpty(),
            )
            assertNull(phone.watchPlan.first().current)
        }

    @Test
    fun separateWatchWorkoutKeepsSamplesWithoutReplacingPhoneWorkout() =
        runBlocking {
            phone.seed()
            phone.saveCurrent(active)
            val started = Journal().start(1100)
            val workout = requireNotNull(started.workout)
            val sample = WatchPoint(1200, 110)
            val offline =
                started
                    .sample(workout.id, sample)
                    .complete(
                        workout.lifts
                            .single()
                            .sets
                            .first()
                            .id,
                        1300,
                    ).finish(1400)
            val result = offline.replay()
            assertEquals(
                offline.workout,
                phone.data
                    .first()
                    .history
                    .single(),
            )
            assertEquals(active, phone.watchPlan.first().current)
            assertEquals(listOf(sample), receiver.points(workout.id).first())
            assertTrue(result.warning.orEmpty().contains("отдельно"))
        }

    // Drop each first reply, reload the watch journal and deliver the second reply twice.
    private suspend fun Journal.replay(): Journal {
        var watch = this
        repeat(queue.size) {
            val lost = receiver.accept(watch.queue.first())
            watch = watch.restored()
            val receipt = receiver.accept(watch.queue.first())
            assertEquals(lost, receipt)
            val frame = Frame(phone.watchPlan.first(), receipt)
            watch = watch.receive(frame)
            assertEquals(watch, watch.receive(frame))
        }
        assertTrue(watch.queue.isEmpty())
        return watch.restored()
    }

    private fun Journal.restored(): Journal = Json.decodeFromString(Json.encodeToString(this))
}
