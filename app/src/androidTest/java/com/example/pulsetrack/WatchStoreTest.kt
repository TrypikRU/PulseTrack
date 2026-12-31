package com.example.pulsetrack

import androidx.room.Room
import androidx.test.platform.app.InstrumentationRegistry
import com.example.pulsetrack.workout.Lift
import com.example.pulsetrack.workout.LiftSet
import com.example.pulsetrack.workout.RoomWorkoutStore
import com.example.pulsetrack.workout.WatchAction
import com.example.pulsetrack.workout.WatchCommand
import com.example.pulsetrack.workout.WatchPoint
import com.example.pulsetrack.workout.WearStore
import com.example.pulsetrack.workout.Workout
import com.example.pulsetrack.workout.WorkoutDatabase
import com.example.pulsetrack.workout.asPlan
import com.example.pulsetrack.workout.completedSets
import com.example.pulsetrack.workout.finishAt
import com.example.pulsetrack.workout.toggleSet
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.UUID

class WatchStoreTest {
    private inline fun WorkoutDatabase.use(block: (WorkoutDatabase) -> Unit) {
        try {
            block(this)
        } finally {
            close()
        }
    }

    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val active =
        Workout(
            name = "Тест",
            startedAt = 1000,
            lifts = listOf(Lift(exerciseId = "squat", sets = List(3) { LiftSet() })),
        )
    private val sets = active.lifts.single().sets

    @Test fun receiptSurvivesRestartAndLateSkipPreservesNewRest() =
        runBlocking {
            val name = "watch-${UUID.randomUUID()}.db"

            fun open() = Room.databaseBuilder(context, WorkoutDatabase::class.java, name).build()
            val first = WatchCommand("1", active.id, WatchAction.COMPLETE, 1200, sets.first().id)
            try {
                open().use { db ->
                    val store = RoomWorkoutStore(db)
                    store.seed()
                    store.saveCurrent(active)
                    assertNull(WearStore(db).accept(first).warning)
                }
                open().use { db ->
                    val watch = WearStore(db)
                    watch.accept(first)
                    watch.accept(first.copy(id = "2", setId = sets[1].id, time = 1300))
                    watch.accept(first.copy(id = "3", action = WatchAction.SKIP))
                    val store = RoomWorkoutStore(db)
                    assertFalse(store.replaceCurrent(active, null))
                    assertFalse(store.replaceCurrent(active, active.copy(name = "Устаревший план")))
                    val result = store.data.first().current!!
                    assertEquals(2, result.completedSets)
                    assertEquals(sets[1].id, result.restSetId)
                    val finish = WatchCommand("4", active.id, WatchAction.FINISH, 1500, snapshot = active)
                    assertNotNull(watch.accept(finish).warning)
                    val done = finish.copy(id = "5", snapshot = result)
                    watch.accept(done)
                    watch.accept(done)
                    assertEquals(
                        1,
                        store.data
                            .first()
                            .history.size,
                    )
                    assertNull(store.data.first().current)
                    val pulse =
                        WatchCommand(
                            "6",
                            active.id,
                            WatchAction.PULSE,
                            1600,
                            samples = listOf(WatchPoint(1300, 100), WatchPoint(1300, 100), WatchPoint(1400, 0)),
                        )
                    watch.accept(pulse)
                    watch.accept(pulse.copy(id = "7"))
                    assertEquals(listOf(WatchPoint(1300, 100)), watch.points(active.id).first())
                }
            } finally {
                context.deleteDatabase(name)
            }
        }

    private fun conflictingSnapshots(end: Workout): List<Workout> {
        val lift = end.lifts.single()
        val done = lift.sets.first()

        fun withSet(set: LiftSet) = end.copy(lifts = listOf(lift.copy(sets = listOf(set) + lift.sets.drop(1))))

        return listOf(
            withSet(done.copy(kg = done.kg + 5.0)),
            withSet(done.copy(reps = done.reps + 1)),
            end.copy(lifts = listOf(lift.copy(exerciseId = "bench"))),
            active.toggleSet(sets.last().id, 1200).finishAt(1500),
            end.copy(id = "wrong-id"),
        )
    }

    @Test
    fun finishChecksActiveAndOlderHistoryWithoutOverwritingEither() =
        runBlocking {
            Room.inMemoryDatabaseBuilder(context, WorkoutDatabase::class.java).build().use { db ->
                val store = RoomWorkoutStore(db)
                val watch = WearStore(db)
                val current = active.toggleSet(sets.first().id, 1200)
                val end = current.finishAt(1500)
                val finish = WatchCommand("finish", end.id, WatchAction.FINISH, 1500, snapshot = end)
                store.seed()
                store.saveCurrent(current)
                val conflicts = conflictingSnapshots(end)
                conflicts.forEachIndexed { index, snapshot ->
                    assertNotNull(watch.accept(finish.copy(id = "active-$index", snapshot = snapshot)).warning)
                }
                assertEquals(current, store.data.first().current)
                assertNull(watch.accept(finish).warning)
                val newer = active.asPlan().copy(startedAt = 2000)
                val newerLift = newer.lifts.single()
                val newerSet = newerLift.sets.first().id
                store.finish(newer.toggleSet(newerSet, 2100).finishAt(2200))
                store.saveCurrent(active.asPlan())
                val before = store.data.first()
                conflicts.forEachIndexed { index, snapshot ->
                    val command = finish.copy(id = "archive-$index", snapshot = snapshot)
                    val receipt = watch.accept(command)
                    assertNotNull(receipt.warning)
                    assertEquals(receipt, watch.accept(command.copy(snapshot = end)))
                }
                assertNull(watch.accept(finish.copy(id = "same", snapshot = end.copy(finishedAt = 1600))).warning)
                assertEquals(before, store.data.first())
            }
        }

    @Test
    fun cancelledSessionRejectsLateSamplesAndStandaloneReplayAfterRestart() =
        runBlocking {
            val name = "cancel-${UUID.randomUUID()}.db"

            fun open() = Room.databaseBuilder(context, WorkoutDatabase::class.java, name).build()

            val start = WatchCommand("start", active.id, WatchAction.START, 1000, standalone = true, snapshot = active)
            val samples = listOf(WatchPoint(1100, 100))
            val pulse = start.copy(id = "pulse", action = WatchAction.PULSE, snapshot = null, samples = samples)
            try {
                open().use { db ->
                    val watch = WearStore(db)
                    assertNull(watch.accept(start).warning)
                    assertNull(watch.accept(pulse).warning)
                    assertEquals(pulse.samples, watch.points(active.id).first())
                    assertTrue(RoomWorkoutStore(db).replaceCurrent(active, null))
                }
                open().use { db ->
                    val watch = WearStore(db)
                    assertNull(watch.accept(pulse).warning)
                    assertNotNull(watch.accept(pulse.copy(id = "late")).warning)
                    assertNotNull(watch.accept(pulse.copy(id = "phone", standalone = false)).warning)
                    assertNotNull(watch.accept(start.copy(id = "again")).warning)
                    val end = active.toggleSet(sets.first().id, 1200).finishAt(1500)
                    val finish = start.copy(id = "end", action = WatchAction.FINISH, snapshot = end)
                    assertNotNull(watch.accept(finish).warning)
                    assertTrue(watch.points(active.id).first().isEmpty())
                    val data = RoomWorkoutStore(db).data.first()
                    assertNull(data.current)
                    assertTrue(data.history.isEmpty())
                }
            } finally {
                context.deleteDatabase(name)
            }
        }

    @Test fun separateWorkoutDoesNotReplaceCurrentPlan() =
        runBlocking {
            Room.inMemoryDatabaseBuilder(context, WorkoutDatabase::class.java).build().use { db ->
                val store = RoomWorkoutStore(db)
                val watch = WearStore(db)
                val plan = Workout(name = "План")
                store.saveCurrent(plan)
                val start = WatchCommand("a", active.id, WatchAction.START, 1000, standalone = true, snapshot = active)
                assertNotNull(watch.accept(start).warning)
                val samples = listOf(WatchPoint(1100, 100))
                val pulse = start.copy(id = "pulse", action = WatchAction.PULSE, snapshot = null, samples = samples)
                assertNotNull(watch.accept(pulse.copy(id = "unknown", standalone = false)).warning)
                assertTrue(watch.points(active.id).first().isEmpty())
                assertNull(watch.accept(pulse).warning)
                val end = active.toggleSet(sets.first().id, 1200).finishAt(1500)
                watch.accept(start.copy(id = "b", action = WatchAction.FINISH, time = 1500, snapshot = end))
                assertEquals(samples, watch.points(end.id).first())
                val data = store.data.first()
                assertEquals(plan, data.current)
                assertEquals(end, data.history.single())
            }
        }
}
