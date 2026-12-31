package com.example.pulsetrack

import androidx.room.Room
import androidx.test.platform.app.InstrumentationRegistry
import com.example.pulsetrack.sync.SyncEngine
import com.example.pulsetrack.workout.Exercise
import com.example.pulsetrack.workout.Lift
import com.example.pulsetrack.workout.RoomWorkoutStore
import com.example.pulsetrack.workout.SyncStore
import com.example.pulsetrack.workout.Workout
import com.example.pulsetrack.workout.WorkoutDatabase
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assume.assumeTrue
import org.junit.Test
import kotlin.time.Duration.Companion.seconds

class SyncApiTest {
    @Test fun workManagerSendsLocalEditWithoutManualSync() =
        runBlocking {
            val context = InstrumentationRegistry.getInstrumentation().targetContext
            val fixture = InstrumentationRegistry.getArguments().getString("syncFixture")
            assumeTrue(context.packageName.endsWith(".uitest") && fixture != null)
            val app = context.applicationContext as PulseTrackApplication
            val engine = app.engine
            val other = Room.inMemoryDatabaseBuilder(context, WorkoutDatabase::class.java).build()
            val reader = SyncEngine.create(context, SyncStore(other), 5098)
            try {
                assertNull(engine.connect(requireNotNull(fixture)))
                assertNull(reader.connect(fixture))
                val exercise = Exercise(name = "Очередь", muscle = "Спина", equipment = "Блок", custom = true)
                app.workouts.saveExercise(exercise)
                withTimeout(45.seconds) {
                    engine.queue.first { it.lastSuccess != null && it.pending == 0 }
                }
                assertNull(reader.sync())
                assertEquals(
                    exercise,
                    RoomWorkoutStore(other)
                        .data
                        .first()
                        .exercises
                        .single { it.id == exercise.id },
                )
            } finally {
                reader.disconnect()
                engine.disconnect()
                other.close()
            }
        }

    @Test fun twoDatabasesConvergeViaLocalServer() =
        runBlocking {
            val context = InstrumentationRegistry.getInstrumentation().targetContext
            val fixture = InstrumentationRegistry.getArguments().getString("syncFixture")
            assumeTrue(context.packageName.endsWith(".uitest") && fixture != null)
            val a = Room.inMemoryDatabaseBuilder(context, WorkoutDatabase::class.java).build()
            val b = Room.inMemoryDatabaseBuilder(context, WorkoutDatabase::class.java).build()
            val first = SyncEngine.create(context, SyncStore(a), 5097)
            val second = SyncEngine.create(context, SyncStore(b), 5098)
            try {
                val left = RoomWorkoutStore(a)
                val right = RoomWorkoutStore(b)
                val exercise = Exercise(name = "Тест", muscle = "Спина", equipment = "Блок", custom = true)
                val plan = Workout(name = "До изменений", lifts = listOf(Lift(exerciseId = exercise.id)))
                left.saveExercise(exercise)
                left.saveTemplate(plan)
                assertNull(first.connect(requireNotNull(fixture)))
                assertNull(second.connect(fixture))
                assertNull(first.sync())
                assertNull(second.sync())
                assertEquals(
                    plan,
                    right.data
                        .first()
                        .templates
                        .single { it.id == plan.id },
                )
                resolveConcurrentEdits(first, second, left, right, plan)
                left.deleteTemplate(plan.id)
                assertNull(first.sync())
                assertNull(second.sync())
                assertNull(
                    right.data
                        .first()
                        .templates
                        .find { it.id == plan.id },
                )
                assertEquals(0, first.queue.first().pending)
            } finally {
                first.disconnect()
                second.disconnect()
                a.close()
                b.close()
            }
        }

    private suspend fun resolveConcurrentEdits(
        first: SyncEngine,
        second: SyncEngine,
        left: RoomWorkoutStore,
        right: RoomWorkoutStore,
        plan: Workout,
    ) {
        left.saveTemplate(plan.copy(name = "Телефон А"))
        right.saveTemplate(plan.copy(name = "Телефон Б"))
        assertNull(first.sync())
        assertNull(second.sync())
        val conflict =
            second.queue
                .first()
                .conflicts
                .single()
        assertNull(second.resolve(conflict, keepLocal = true))
        assertNull(second.sync())
        assertNull(first.sync())
        assertEquals(
            "Телефон Б",
            left.data
                .first()
                .templates
                .single { it.id == plan.id }
                .name,
        )
    }
}
