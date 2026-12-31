package com.example.pulsetrack

import androidx.room.Room
import androidx.test.platform.app.InstrumentationRegistry
import com.example.pulsetrack.workout.Change
import com.example.pulsetrack.workout.Exercise
import com.example.pulsetrack.workout.Lift
import com.example.pulsetrack.workout.Push
import com.example.pulsetrack.workout.RoomWorkoutStore
import com.example.pulsetrack.workout.SyncStore
import com.example.pulsetrack.workout.WatchAction
import com.example.pulsetrack.workout.WatchCommand
import com.example.pulsetrack.workout.WatchPoint
import com.example.pulsetrack.workout.WearStore
import com.example.pulsetrack.workout.Workout
import com.example.pulsetrack.workout.WorkoutDatabase
import com.example.pulsetrack.workout.asPlan
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.UUID

class SyncStoreTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext
    private val file = "sync-test-${UUID.randomUUID()}.db"

    private fun open() =
        Room
            .databaseBuilder(context, WorkoutDatabase::class.java, file)
            .addMigrations(
                WorkoutDatabase.MIGRATION_1_2,
                WorkoutDatabase.MIGRATION_2_3,
                WorkoutDatabase.MIGRATION_3_4,
                WorkoutDatabase.MIGRATION_4_5,
            ).build()

    private var db = open()
    private var store = RoomWorkoutStore(db)
    private var sync = SyncStore(db)

    private fun reopen() {
        db.close()
        db = open()
        store = RoomWorkoutStore(db)
        sync = SyncStore(db)
    }

    private fun Push.accepted(version: Long) = Change(kind, id, version, payload)

    private suspend fun secondDevice(block: suspend (WorkoutDatabase) -> Unit) {
        val device = Room.inMemoryDatabaseBuilder(context, WorkoutDatabase::class.java).build()
        try {
            block(device)
        } finally {
            device.close()
        }
    }

    @After fun cleanup() {
        db.close()
        context.deleteDatabase(file)
    }

    private fun createLegacyDatabase(
        version: Int,
        populate: (android.database.sqlite.SQLiteDatabase) -> Unit,
    ) {
        db.close()
        val path = "${WorkoutDatabase::class.java.name}/$version.json"
        val schema =
            instrumentation.context.assets
                .open(path)
                .bufferedReader()
                .use { JSONObject(it.readText()) }
        val tables = schema.getJSONObject("database").getJSONArray("entities")
        context.openOrCreateDatabase(file, 0, null).use { sql ->
            for (i in 0 until tables.length()) {
                val table = tables.getJSONObject(i)

                fun create(item: JSONObject) {
                    sql.execSQL(item.getString("createSql").replace($$"${TABLE_NAME}", table.getString("tableName")))
                }
                create(table)
                val indices = table.optJSONArray("indices") ?: continue
                for (j in 0 until indices.length()) create(indices.getJSONObject(j))
            }
            populate(sql)
            sql.version = version
        }
        reopen()
    }

    @Test
    fun migrateVersionFourKeepsWatchSamplesAndReceipts() =
        runBlocking {
            createLegacyDatabase(4) { sql ->
                sql.execSQL("INSERT INTO workouts VALUES ('c', 'CURRENT', 'Live', 3, NULL, NULL, NULL)")
                sql.execSQL("INSERT INTO watch_points VALUES ('c', 10, 90)")
                sql.execSQL("INSERT INTO watch_receipts VALUES ('old', 'saved')")
            }
            val watch = WearStore(db)
            val samples = listOf(WatchPoint(11, 92))
            val pulse = WatchCommand("old", "c", WatchAction.PULSE, 11, samples = samples, standalone = true)
            assertEquals("saved", watch.accept(pulse).warning)
            assertEquals(listOf(WatchPoint(10, 90)), watch.points("c").first())
            store.discardCurrent()
            assertTrue(watch.accept(pulse.copy(id = "late")).warning != null)
            assertTrue(watch.points("c").first().isEmpty())
        }

    @Test fun migrateVersionOneAndBindExactlyOnce() =
        runBlocking {
            createLegacyDatabase(1) { sql ->
                sql.execSQL("INSERT INTO exercises VALUES ('x', 'Custom', 'A', 'B', 0, 1)")
                sql.execSQL("INSERT INTO exercises VALUES ('squat', 'Squat', 'A', 'B', 1, 0)")
                sql.execSQL("INSERT INTO workouts VALUES ('t', 'TEMPLATE', 'Plan', NULL, NULL, NULL, NULL)")
                sql.execSQL("INSERT INTO workouts VALUES ('w', 'HISTORY', 'Done', 1, 2, NULL, NULL)")
                sql.execSQL("INSERT INTO workouts VALUES ('c', 'CURRENT', 'Live', 3, NULL, 40, 's')")
                sql.execSQL("INSERT INTO lifts VALUES ('l', 'c', 0, 'x', 30)")
                sql.execSQL("INSERT INTO lift_sets VALUES ('s', 'l', 0, 10, 5.0, 1)")
            }
            assertTrue(sync.bind("a"))
            assertEquals(4, sync.state.first().pending)
            val current = checkNotNull(store.data.first().current)
            assertEquals(40L, current.restUntil)
            assertTrue(
                current.lifts
                    .single()
                    .sets
                    .single()
                    .done,
            )
            val ids = mutableSetOf<String>()
            repeat(4) {
                val push = checkNotNull(sync.next())
                ids.add(push.id)
                sync.ack(push, push.accepted(it + 1L))
            }
            assertEquals(setOf("x", "squat", "t", "w"), ids)
            sync.completed(42)
            reopen()
            assertFalse(sync.bind("b"))
            assertTrue(sync.bind("a"))
            assertNull(sync.next())
            assertEquals(42L, sync.state.first().lastSuccess)
        }

    @Test fun immutableRetryThenDeleteWhileInFlight() =
        runBlocking {
            val template = Workout(name = "Plan")
            store.saveTemplate(template)
            sync.bind("a")
            val first = checkNotNull(sync.next())
            val revision = sync.state.first().revision
            store.deleteTemplate(template.id)
            reopen()
            assertEquals(first, sync.next())
            assertTrue(sync.state.first().revision > revision)
            sync.ack(first, first.accepted(8))
            val deletion = checkNotNull(sync.next())
            assertNull(deletion.payload)
            assertEquals(8L, deletion.baseVersion)
            assertNotEquals(first.operationId, deletion.operationId)
            sync.ack(first, first.accepted(8))
            assertEquals(deletion, sync.next())
            sync.ack(deletion, deletion.accepted(9))
            assertNull(sync.next())
        }

    @Test fun missingDependenciesAreRetriedAfterExerciseArrives() =
        runBlocking {
            sync.bind("a")
            store.seed()
            val custom = Exercise(name = "Custom", muscle = "A", equipment = "B", custom = true)
            store.saveExercise(custom)
            val plan = Workout(name = "Plan", lifts = listOf(Lift(exerciseId = custom.id), Lift(exerciseId = "squat")))
            store.saveTemplate(plan)
            val finished = plan.asPlan().copy(startedAt = 1, finishedAt = 5)
            store.finish(finished)
            val changes =
                (1L..3L).map { version ->
                    val push = checkNotNull(sync.next())
                    push.accepted(version).also { sync.ack(push, it) }
                }
            assertEquals("exercise", changes.first().kind)
            secondDevice { other ->
                val target = SyncStore(other)
                target.bind("a")
                val local = RoomWorkoutStore(other)
                val draft = Workout(name = "Draft")
                local.saveCurrent(draft)
                target.apply(changes.drop(1))
                assertEquals(3L, target.cursor())
                assertEquals(2, target.state.first().deferredDownloads)
                target.apply(listOf(changes.first().copy(version = 4)))
                assertEquals(0, target.state.first().deferredDownloads)
                val data = local.data.first()
                assertEquals(draft, data.current)
                assertEquals(listOf(plan), data.templates)
                assertEquals(listOf(finished), data.history)
                assertTrue(custom in data.exercises)
                assertEquals(4L, target.cursor())
                assertNull(target.next())
            }
        }

    @Test fun conflictSurvivesRestartAndBothChoicesAreExplicit() =
        runBlocking {
            sync.bind("a")
            val plan = Workout(name = "Local")
            store.saveTemplate(plan)
            val push = checkNotNull(sync.next())
            val remote = push.accepted(5).copy(payload = push.payload!!.replace("Local", "Other"))
            sync.conflict(push, remote)
            val stale =
                sync.state
                    .first()
                    .conflicts
                    .single()
            store.saveTemplate(plan.copy(name = "Edited"))
            reopen()
            assertFalse(sync.resolve(stale, keepLocal = false))
            assertNull(sync.next())
            val conflict =
                sync.state
                    .first()
                    .conflicts
                    .single()
            assertTrue(conflict.local!!.contains("Edited"))
            assertEquals(remote.payload, conflict.remote)
            assertTrue(sync.resolve(conflict, keepLocal = true))
            val retry = checkNotNull(sync.next())
            assertEquals(5L, retry.baseVersion)
            assertEquals(conflict.local, retry.payload)
            sync.ack(retry, retry.accepted(6))
            acceptRemoteAfterLocalDeletion(plan.id, remote)
        }

    private suspend fun acceptRemoteAfterLocalDeletion(
        planId: String,
        remote: Change,
    ) {
        store.deleteTemplate(planId)
        sync.apply(listOf(remote.copy(version = 7)))
        assertNull(sync.next())
        assertNull(
            sync.state
                .first()
                .conflicts
                .single()
                .local,
        )
        assertTrue(
            sync.resolve(
                sync.state
                    .first()
                    .conflicts
                    .single(),
                keepLocal = false,
            ),
        )
        assertEquals(
            "Other",
            store.data
                .first()
                .templates
                .single()
                .name,
        )
        assertTrue(
            sync.state
                .first()
                .conflicts
                .isEmpty(),
        )
        assertNull(sync.next())
    }

    @Test fun completedWorkoutConflictReplacesAllSetsWithoutTouchingCurrent() =
        runBlocking {
            sync.bind("a")
            store.seed()
            val lift = Lift(exerciseId = "squat")
            val local = Workout(name = "Same session", startedAt = 1, finishedAt = 2, lifts = listOf(lift))
            store.finish(local)
            val draft = local.asPlan()
            store.saveCurrent(draft)
            val push = checkNotNull(sync.next())
            val otherSet = lift.sets.single().copy(reps = 15, done = true)
            val other = local.copy(lifts = listOf(lift.copy(sets = listOf(otherSet))))
            secondDevice { device ->
                val second = SyncStore(device)
                second.bind("a")
                RoomWorkoutStore(device).apply {
                    seed()
                    finish(other)
                }
                sync.conflict(push, checkNotNull(second.next()).accepted(3))
            }
            assertEquals(
                local,
                store.data
                    .first()
                    .history
                    .single(),
            )
            assertTrue(
                sync.resolve(
                    sync.state
                        .first()
                        .conflicts
                        .single(),
                    keepLocal = false,
                ),
            )
            assertEquals(
                other,
                store.data
                    .first()
                    .history
                    .single(),
            )
            assertEquals(draft, store.data.first().current)
            assertNull(sync.next())
        }

    @Test fun sameFavoriteOnBothDevicesNeedsNoConflictChoice() =
        runBlocking {
            sync.bind("a")
            store.seed()
            val favorite =
                store.data
                    .first()
                    .exercises
                    .first()
                    .copy(favorite = true)
            store.saveExercise(favorite)
            val push = checkNotNull(sync.next())
            sync.conflict(push, push.accepted(4))
            assertTrue(
                sync.state
                    .first()
                    .conflicts
                    .isEmpty(),
            )
            assertNull(sync.next())
            store.saveExercise(favorite.copy(favorite = false))
            assertEquals(4L, checkNotNull(sync.next()).baseVersion)
        }

    @Test fun failedQueueInsertRollsBackDomainWrite() =
        runBlocking {
            db.openHelper.writableDatabase.execSQL(
                """CREATE TRIGGER reject_push BEFORE INSERT ON sync_operations
               BEGIN SELECT RAISE(ABORT, 'queue full'); END""",
            )
            assertTrue(runCatching { store.saveTemplate(Workout(name = "Plan")) }.isFailure)
            assertTrue(
                store.data
                    .first()
                    .templates
                    .isEmpty(),
            )
            assertEquals(0, sync.state.first().pending)
        }

    @Test fun badTemplateDoesNotBlockHistoryAndRecoversAfterRestart() =
        runBlocking {
            sync.bind("a")
            val original = Change("template", "t", 1, """{"id":"t","name":"Original"}""")
            sync.apply(listOf(original))
            val bad =
                original.copy(
                    version = 2,
                    payload =
                        """{"id":"t","name":"Bad","lifts":[{"id":"l","exerciseId":"missing","sets":[]}]}""",
                )
            val good = Change("workout", "b", 3, """{"id":"b","name":"Good","finishedAt":100}""")
            sync.apply(listOf(bad, good))
            reopen()
            sync.apply(emptyList())
            assertEquals(3L, sync.cursor())
            assertEquals(1, sync.state.first().deferredDownloads)
            val data = store.data.first()
            assertEquals("Original", data.templates.single().name)
            assertEquals("Good", data.history.single().name)
            sync.apply(listOf(original.copy(version = 4, payload = """{"id":"t","name":"Fixed"}""")))
            assertEquals(
                "Fixed",
                store.data
                    .first()
                    .templates
                    .single()
                    .name,
            )
            assertEquals(0, sync.state.first().deferredDownloads)
        }

    @Test fun malformedDownloadCanBeDeletedOrResolvedAfterLocalEdit() =
        runBlocking {
            sync.bind("a")
            val invalid = Change("template", "t", 1, "{}")
            sync.apply(listOf(invalid, invalid.copy(id = "u", version = 2)))
            assertEquals(2, sync.state.first().deferredDownloads)
            store.saveTemplate(Workout(id = "t", name = "Local"))
            sync.apply(listOf(Change("template", "u", 3, null)))
            val state = sync.state.first()
            assertEquals(0, state.deferredDownloads)
            assertTrue(sync.resolve(state.conflicts.single(), keepLocal = true))
            assertEquals(1L, checkNotNull(sync.next()).baseVersion)
        }

    @Test fun rejectedUploadYieldsToOtherChangesAndPreservesConcurrentEdit() =
        runBlocking {
            sync.bind("a")
            val template = Workout(name = "Rejected")
            store.saveTemplate(template)
            val rejected = checkNotNull(sync.next())
            store.saveTemplate(Workout(name = "Other"))
            sync.reject(rejected)
            reopen()
            assertEquals(1, sync.state.first().deferredUploads)
            val other = checkNotNull(sync.next())
            assertNotEquals(rejected.id, other.id)
            sync.ack(other, other.accepted(1))
            assertNull(sync.next())
            assertTrue(sync.prepareUploads())
            val retry = checkNotNull(sync.next())
            assertEquals(rejected.id, retry.id)
            store.saveTemplate(template.copy(name = "Updated"))
            sync.reject(retry)
            assertTrue(checkNotNull(sync.next()).payload!!.contains("Updated"))
            assertEquals(0, sync.state.first().deferredUploads)
        }

    @Test fun storageErrorDoesNotAdvanceCursor() =
        runBlocking {
            sync.bind("a")
            db.openHelper.writableDatabase.execSQL(
                """CREATE TRIGGER reject_state BEFORE INSERT ON sync_operations
               BEGIN SELECT RAISE(ABORT, 'queue full'); END""",
            )
            val change = Change("template", "t", 1, """{"id":"t","name":"Plan"}""")
            assertTrue(runCatching { sync.apply(listOf(change)) }.isFailure)
            assertEquals(0L, sync.cursor())
            assertTrue(
                store.data
                    .first()
                    .templates
                    .isEmpty(),
            )
        }
}
