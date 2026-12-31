package com.example.pulsetrack

import androidx.room.Room
import androidx.test.platform.app.InstrumentationRegistry
import com.example.pulsetrack.workout.Exercise
import com.example.pulsetrack.workout.Lift
import com.example.pulsetrack.workout.LiftSet
import com.example.pulsetrack.workout.RoomWorkoutStore
import com.example.pulsetrack.workout.Workout
import com.example.pulsetrack.workout.WorkoutDatabase
import com.example.pulsetrack.workout.asPlan
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.UUID
import kotlin.time.Duration.Companion.seconds

class WorkoutStoreTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val file = "workout-test-${UUID.randomUUID()}.db"

    private fun openDatabase() = Room.databaseBuilder(context, WorkoutDatabase::class.java, file).build()

    private var db = openDatabase()
    private var store = RoomWorkoutStore(db)

    private fun reopen() {
        db.close()
        db = openDatabase()
        store = RoomWorkoutStore(db)
    }

    @After fun cleanup() {
        db.close()
        context.deleteDatabase(file)
    }

    @Test fun repeatedSeedPreservesFavoritesAndCustomExercises() =
        runBlocking {
            store.seed()
            val initial = store.data.first().exercises
            assertTrue(initial.size >= 20)
            val favorite = initial.first().copy(favorite = true)
            val custom = Exercise(name = "Тест", muscle = "Ноги", equipment = "Гантели", custom = true)
            store.saveExercise(favorite)
            store.saveExercise(custom)
            reopen()
            store.seed()
            val saved = store.data.first().exercises
            assertEquals(initial.size + 1, saved.size)
            assertTrue(favorite in saved && custom in saved)
        }

    @Test fun reopenRestoresDraftThenActiveWorkoutAndOrderedHistory() =
        runBlocking {
            store.seed()
            val exercise =
                store.data
                    .first()
                    .exercises
                    .first()
            val set = LiftSet(reps = 8, kg = 12.5)
            val lift = Lift(exerciseId = exercise.id, restSeconds = 45, sets = listOf(set, LiftSet()))
            val other = Lift(exerciseId = exercise.id)
            val draft = Workout(name = "План", lifts = listOf(other, lift))
            store.saveCurrent(draft)
            reopen()
            assertEquals(draft, store.data.first().current)

            val active =
                draft.copy(
                    startedAt = 1000L,
                    restUntil = 50000L,
                    restSetId = set.id,
                    lifts = listOf(lift.copy(sets = listOf(set.copy(done = true), lift.sets.last())), other),
                )
            store.saveCurrent(active)
            reopen()
            assertEquals(active, store.data.first().current)

            val finished = active.copy(finishedAt = 60000L, restUntil = null, restSetId = null)
            val snapshots =
                withTimeout(10.seconds) {
                    store.data
                        .onEach { if (it.current != null) store.finish(finished) }
                        .take(2)
                        .toList()
                }
            assertEquals(active, snapshots.first().current)
            assertNull(snapshots.last().current)
            assertEquals(listOf(finished), snapshots.last().history)

            val next =
                Workout(
                    name = "Вторая",
                    startedAt = 70000L,
                    lifts = listOf(Lift(exerciseId = exercise.id, sets = listOf(LiftSet(done = true)))),
                )
            store.saveCurrent(next)
            val second = next.copy(finishedAt = 80000L)
            store.finish(second)
            reopen()
            assertNull(store.data.first().current)
            assertEquals(listOf(second, finished), store.data.first().history)
        }

    @Test fun invalidExerciseRollsBackReplacement() =
        runBlocking {
            store.seed()
            val lift =
                Lift(
                    exerciseId =
                        store.data
                            .first()
                            .exercises
                            .first()
                            .id,
                )
            val current = Workout(name = "Исходная", lifts = listOf(lift))
            store.saveCurrent(current)
            val invalid = current.copy(lifts = listOf(lift.copy(exerciseId = "missing")))
            assertTrue(runCatching { store.saveCurrent(invalid) }.isFailure)
            assertEquals(current, store.data.first().current)
        }

    @Test fun templatesAndCurrentAreIndependent() =
        runBlocking {
            store.seed()
            val exerciseId =
                store.data
                    .first()
                    .exercises
                    .first()
                    .id
            val template = Workout(name = "Шаблон", lifts = listOf(Lift(exerciseId = exerciseId)))
            store.saveTemplate(template)
            val plan = template.asPlan()
            val lift = plan.lifts.single()
            val workout = plan.copy(lifts = listOf(lift.copy(sets = listOf(lift.sets.single().copy(reps = 5)))))
            store.saveCurrent(workout)
            reopen()
            assertEquals(listOf(template), store.data.first().templates)
            store.deleteTemplate(template.id)
            assertTrue(
                store.data
                    .first()
                    .templates
                    .isEmpty(),
            )
            assertEquals(workout, store.data.first().current)
            store.discardCurrent()
            assertNull(store.data.first().current)
        }
}
