package com.example.pulsetrack.sync

import androidx.room.Room
import androidx.test.platform.app.InstrumentationRegistry
import com.example.pulsetrack.workout.Change
import com.example.pulsetrack.workout.Push
import com.example.pulsetrack.workout.RoomWorkoutStore
import com.example.pulsetrack.workout.SyncStore
import com.example.pulsetrack.workout.Workout
import com.example.pulsetrack.workout.WorkoutDatabase
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import retrofit2.Response
import java.io.IOException

class SyncRecoveryTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val db = Room.inMemoryDatabaseBuilder(context, WorkoutDatabase::class.java).build()
    private val training = RoomWorkoutStore(db)
    private val server = Server()
    private val engine = newEngine("first")

    @After
    fun closeDatabase() = db.close()

    @Test
    fun rejectedUploadWaitsForManualRetryWithoutBlockingOtherChanges() =
        runBlocking {
            val rejected = Workout(name = "Rejected")
            val other = Workout(name = "Other")
            training.saveTemplate(rejected)
            training.saveTemplate(other)
            server.rejectId = rejected.id

            assertNull(engine.sync(onlyPending = true))
            assertEquals(listOf(rejected.id, other.id), server.requests.map { it.id })
            assertEquals(1, engine.queue.first().deferredUploads)
            assertEquals(1, engine.queue.first().pending)
            assertNull(engine.sync(onlyPending = true))
            assertEquals(2, server.requests.size)
            assertEquals(listOf(0L), server.cursors)

            assertNull(engine.sync())
            val retry = server.requests.last()
            val original = server.requests.first()
            assertNotEquals(original.operationId, retry.operationId)
            assertEquals(original.copy(operationId = retry.operationId), retry)
            assertEquals(0, engine.queue.first().deferredUploads)
            assertEquals(0, engine.queue.first().pending)
        }

    @Test
    fun lostAcknowledgementIsReplayedBeforeNewEditInAnotherSession() =
        runBlocking {
            val original = Workout(name = "First")
            training.saveTemplate(original)
            server.loseNextResponse = true
            assertEquals(Issue.Network, engine.sync())
            val sent = server.requests.single()
            assertNull(engine.queue.first().lastSuccess)
            val updated = original.copy(name = "Updated")
            training.saveTemplate(updated)

            val resumed = newEngine("second")
            assertNull(resumed.sync(onlyPending = true))
            assertEquals(3, server.requests.size)
            assertEquals(sent, server.requests[1])
            val edit = server.requests.last()
            assertNotEquals(sent.operationId, edit.operationId)
            assertEquals(1L, edit.baseVersion)
            assertEquals(wire.encodeToString(updated), edit.payload)
            assertEquals(2L, SyncStore(db).cursor())
            assertEquals(0, resumed.queue.first().pending)
            assertEquals(
                0,
                resumed.queue
                    .first()
                    .conflicts.size,
            )
            assertNotNull(resumed.queue.first().lastSuccess)
        }

    @Test
    fun interruptedPullRetainsLocalEditAndRestartsFromCommittedCursor() =
        runBlocking {
            val remote = Workout(name = "Remote")
            val local = Workout(name = "Local")
            val change = Change("template", remote.id, 1, wire.encodeToString(remote))
            server.accepted["remote"] = change
            server.pageOverride = { after ->
                if (after > 0) {
                    training.saveTemplate(local)
                    throw IOException()
                }
                Page(listOf(change), true)
            }
            assertEquals(Issue.Network, engine.sync())
            assertEquals(0L, SyncStore(db).cursor())
            assertEquals(listOf(local), training.data.first().templates)
            assertEquals(1, engine.queue.first().pending)
            assertNull(engine.queue.first().lastSuccess)

            server.pageOverride = null
            assertNull(engine.sync(onlyPending = true))
            assertEquals(listOf(0L, 1L, 0L), server.cursors)
            assertEquals(local.id, server.requests.single().id)
            assertEquals(
                setOf(local, remote),
                training.data
                    .first()
                    .templates
                    .toSet(),
            )
            assertEquals(2L, SyncStore(db).cursor())
            assertEquals(0, engine.queue.first().pending)
            assertEquals(SyncStatus(connected = true), engine.status.value)
        }

    private fun newEngine(token: String): SyncEngine {
        val sessions =
            object : Sessions {
                override fun read() = Session(token, "unused", "account")

                override fun save(session: Session) = error("Unexpected session change")

                override fun clear() = error("Unexpected logout")
            }
        return SyncEngine(SyncStore(db), sessions, Exchange(server, sessions))
    }

    private class Server : SyncApi {
        val requests = mutableListOf<Push>()
        val cursors = mutableListOf<Long>()
        val accepted = mutableMapOf<String, Change>()
        var rejectId: String? = null
        var loseNextResponse = false
        var pageOverride: (suspend (Long) -> Page)? = null

        override suspend fun login(credentials: Login) = error("Unexpected login")

        override suspend fun refresh(request: Refresh) = error("Unexpected refresh")

        override suspend fun push(
            bearer: String,
            push: Push,
        ): Response<Change> {
            requests.add(push)
            if (push.id == rejectId) {
                rejectId = null
                return Response.error(422, "".toResponseBody())
            }
            val change =
                accepted.getOrPut(push.operationId) {
                    Change(push.kind, push.id, accepted.size + 1L, push.payload)
                }
            if (loseNextResponse) {
                loseNextResponse = false
                throw IOException()
            }
            return Response.success(change)
        }

        override suspend fun pull(
            bearer: String,
            after: Long,
        ): Response<Page> {
            cursors.add(after)
            val page = pageOverride?.invoke(after) ?: Page(accepted.values.filter { it.version > after }, false)
            return Response.success(page)
        }
    }
}
