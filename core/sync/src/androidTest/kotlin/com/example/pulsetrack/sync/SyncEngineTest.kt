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
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import retrofit2.Response

class SyncEngineTest {
    @Test fun editDuringPullIsUploadedBeforeWorkerFinishes() =
        runBlocking {
            val context = InstrumentationRegistry.getInstrumentation().targetContext
            val db = Room.inMemoryDatabaseBuilder(context, WorkoutDatabase::class.java).build()
            try {
                val training = RoomWorkoutStore(db)
                val first = Workout(name = "First")
                val second = Workout(name = "Second")
                training.saveTemplate(first)
                val sessions =
                    object : Sessions {
                        override fun read() = Session("test", "test", "account")

                        override fun save(session: Session) = error("Unexpected session change")

                        override fun clear() = error("Unexpected logout")
                    }
                val sent = mutableListOf<String>()
                var pages = 0
                val api =
                    object : SyncApi {
                        override suspend fun login(credentials: Login) = error("Unexpected login")

                        override suspend fun refresh(request: Refresh) = error("Unexpected refresh")

                        override suspend fun push(
                            bearer: String,
                            push: Push,
                        ): Response<Change> {
                            sent.add(push.id)
                            return Response.success(Change(push.kind, push.id, sent.size.toLong(), push.payload))
                        }

                        override suspend fun pull(
                            bearer: String,
                            after: Long,
                        ): Response<Page> {
                            pages++
                            training.saveTemplate(second)
                            return Response.success(Page(emptyList(), false))
                        }
                    }
                val engine = SyncEngine(SyncStore(db), sessions, Exchange(api, sessions))
                assertNull(engine.sync(onlyPending = true))
                assertEquals(listOf(first.id, second.id), sent)
                assertEquals(0, engine.queue.first().pending)
                assertNull(engine.sync(onlyPending = true))
                assertEquals(1, pages)
            } finally {
                db.close()
            }
        }
}
