package com.example.pulsetrack

import androidx.room.Room
import androidx.test.platform.app.InstrumentationRegistry
import com.example.pulsetrack.workout.*
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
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
    private val active = Workout(name = "Тест", startedAt = 1000,
        lifts = listOf(Lift(exerciseId = "squat", sets = List(3) { LiftSet() })))
    private val sets = active.lifts.single().sets

    @Test fun receiptSurvivesRestartAndLateSkipPreservesNewRest() = runBlocking {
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
                assertEquals(1, store.data.first().history.size)
                assertNull(store.data.first().current)
                val pulse = WatchCommand("6", active.id, WatchAction.PULSE, 1600,
                    samples = listOf(WatchPoint(1300, 100), WatchPoint(1300, 100), WatchPoint(1400, 0)))
                watch.accept(pulse)
                watch.accept(pulse.copy(id = "7"))
                assertEquals(listOf(WatchPoint(1300, 100)), watch.points(active.id).first())
            }
        } finally {
            context.deleteDatabase(name)
        }
    }

    @Test fun separateWorkoutDoesNotReplaceCurrentPlan() = runBlocking {
        Room.inMemoryDatabaseBuilder(context, WorkoutDatabase::class.java).build().use { db ->
            val store = RoomWorkoutStore(db)
            val watch = WearStore(db)
            val plan = Workout(name = "План")
            store.saveCurrent(plan)
            val start = WatchCommand("a", active.id, WatchAction.START, 1000, standalone = true, snapshot = active)
            assertNotNull(watch.accept(start).warning)
            val end = active.toggleSet(sets.first().id, 1200).finishAt(1500)
            watch.accept(start.copy(id = "b", action = WatchAction.FINISH, time = 1500, snapshot = end))
            val data = store.data.first()
            assertEquals(plan, data.current)
            assertEquals(end, data.history.single())
        }
    }
}
