package com.example.pulsetrack

import android.util.Log
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.test.platform.app.InstrumentationRegistry
import com.example.pulsetrack.workout.Lift
import com.example.pulsetrack.workout.LiftSet
import com.example.pulsetrack.workout.RoomWorkoutStore
import com.example.pulsetrack.workout.WatchAction
import com.example.pulsetrack.workout.WatchCommand
import com.example.pulsetrack.workout.WearStore
import com.example.pulsetrack.workout.Workout
import com.example.pulsetrack.workout.WorkoutDatabase
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.util.UUID
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.Executor
import kotlin.time.measureTime

class DatabasePerformanceTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val file = "performance-${UUID.randomUUID()}.db"
    private val reads = ConcurrentLinkedQueue<String>()
    private val db =
        Room
            .databaseBuilder(context, WorkoutDatabase::class.java, file)
            .setQueryCallback(
                RoomDatabase.QueryCallback { sql, _ ->
                    if (sql.startsWith("SELECT")) reads.add(sql)
                },
                Executor { it.run() },
            ).build()
    private val store = RoomWorkoutStore(db)
    private val current =
        Workout(
            id = "active",
            name = "Тест",
            startedAt = 3_000L,
            lifts =
                listOf(
                    Lift("z", "squat", sets = listOf(LiftSet("b"), LiftSet("a"))),
                    Lift("a", "squat", sets = emptyList()),
                ),
        )

    @Before fun seedHistory() =
        runBlocking {
            store.seed()
            val sql = db.openHelper.writableDatabase
            sql.execSQL(
                """WITH RECURSIVE n(i) AS (VALUES(1) UNION ALL SELECT i+1 FROM n WHERE i<1000)
               INSERT INTO workouts(id, kind, name, startedAt, finishedAt)
               SELECT 'h'||i, 'HISTORY', 'Synthetic', i, i+1 FROM n""",
            )
            sql.execSQL(
                """WITH n(i) AS (VALUES(0),(1),(2),(3),(4))
               INSERT INTO lifts(id, workoutId, position, exerciseId, restSeconds)
               SELECT id||'-'||i, id, i, 'squat', 90 FROM workouts CROSS JOIN n""",
            )
            sql.execSQL(
                """WITH n(i) AS (VALUES(0),(1),(2),(3))
               INSERT INTO lift_sets(id, liftId, position, reps, kg, done)
               SELECT id||'-'||i, id, i, 10, 25, 1 FROM lifts CROSS JOIN n""",
            )
            store.saveCurrent(current)
            reads.clear()
        }

    @After fun cleanup() {
        db.close()
        context.deleteDatabase(file)
    }

    @Test fun compareFullSnapshotWithCurrentOnlyCheck() =
        runBlocking {
            assertEquals(current, store.data.first().current)
            assertEquals(current, store.currentSession.first())
            // Report medians without imposing a device-dependent timing threshold.
            val fullTimes = mutableListOf<Long>()
            val narrowTimes = mutableListOf<Long>()
            repeat(5) {
                fullTimes += measureTime { assertEquals(current, store.data.first().current) }.inWholeMicroseconds
                narrowTimes += measureTime { assertEquals(current, store.currentSession.first()) }.inWholeMicroseconds
            }
            Log.i(
                "PulseTrackRoom",
                "1000 workouts, 20000 sets, median of 5 (us): " +
                    "fullFlow=${fullTimes.sorted()[2]} currentFlow=${narrowTimes.sorted()[2]}",
            )
            assertFalse(store.replaceCurrent(current.copy(restUntil = 42L), null))
        }

    @Test fun phoneAndWatchUseIndexedChildrenAndPreserveHistory() =
        runBlocking {
            val renamed = current.copy(name = "Изменено")
            assertTrue(store.replaceCurrent(current, renamed))
            assertScopedReads()
            reads.clear()
            val command = WatchCommand("1", current.id, WatchAction.COMPLETE, 4_000L, "a")
            assertNull(WearStore(db).accept(command).warning)
            assertScopedReads()
            assertFalse(store.replaceCurrent(renamed, null))
            val snapshot = store.data.first()
            assertEquals(1000, snapshot.history.size)
            assertEquals(20000, snapshot.history.sumOf { w -> w.lifts.sumOf { it.sets.size } })
            assertEquals("a", snapshot.current?.restSetId)
            assertEquals(renamed.name, snapshot.current?.name)
            val active = requireNotNull(snapshot.current)
            assertEquals(active, store.currentSession.first())
            val plan = store.watchPlan.first()
            assertEquals(active, plan.current)
            assertEquals(snapshot.history.first(), plan.latest)
            assertEquals(mapOf("squat" to snapshot.exercises.single { it.id == "squat" }.name), plan.names)
            assertTrue(
                store.replaceCurrent(active, active.copy(finishedAt = 5_000L, restUntil = null, restSetId = null)),
            )
            assertNull(store.currentSession.first())
            val finishedPlan = store.watchPlan.first()
            assertNull(finishedPlan.current)
            assertEquals(active.id, finishedPlan.latest?.id)
            assertEquals(
                1001,
                store.data
                    .first()
                    .history.size,
            )
        }

    private fun assertScopedReads() {
        val queries = reads.toList()
        assertFalse(queries.any { it.contains("FROM exercises") })
        val workouts = queries.filter { it.contains("FROM workouts") }
        assertTrue(workouts.any { it.contains("kind = 'CURRENT'") })
        assertTrue(workouts.all { it.contains("WHERE") })
        val children = queries.filter { it.contains("FROM lifts") || it.contains("FROM lift_sets") }
        assertEquals(2, children.size)
        val plans =
            children.map { query ->
                db.openHelper.readableDatabase.query("EXPLAIN QUERY PLAN $query", arrayOf(current.id)).use { cursor ->
                    buildList { while (cursor.moveToNext()) add(cursor.getString(3)) }.joinToString()
                }
            }
        assertTrue(plans.toString(), plans.all { "index_lifts_workoutId_position" in it && "SCAN" !in it })
        assertTrue(plans.toString(), plans.any { "index_lift_sets_liftId_position" in it })
    }
}
