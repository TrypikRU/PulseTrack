package com.example.pulsetrack.workout.ui

import androidx.lifecycle.viewModelScope
import com.example.pulsetrack.workout.Exercise
import com.example.pulsetrack.workout.Lift
import com.example.pulsetrack.workout.LiftSet
import com.example.pulsetrack.workout.TrainingData
import com.example.pulsetrack.workout.Workout
import com.example.pulsetrack.workout.WorkoutStore
import com.example.pulsetrack.workout.asPlan
import com.example.pulsetrack.workout.toggleSet
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class WorkoutViewModelTest {
    private class Store : WorkoutStore {
        override val data = MutableStateFlow(TrainingData())
        var write: suspend (Workout) -> Unit = { commit(it) }
        var seedError = false
        var finishError = false
        var concurrent: Workout? = null

        override suspend fun replaceCurrent(
            expected: Workout?,
            replacement: Workout?,
        ): Boolean {
            concurrent?.let {
                commit(it)
                return false
            }
            when {
                replacement == null -> discardCurrent()
                replacement.finishedAt != null -> finish(replacement)
                else -> saveCurrent(replacement)
            }
            return true
        }

        fun commit(workout: Workout) {
            data.value = data.value.copy(current = workout)
        }

        override suspend fun seed() {
            check(!seedError)
        }

        override suspend fun saveCurrent(workout: Workout) = write(workout)

        override suspend fun saveExercise(exercise: Exercise) = Unit

        override suspend fun saveTemplate(workout: Workout) = Unit

        override suspend fun deleteTemplate(id: String) = Unit

        override suspend fun discardCurrent() {
            data.value = data.value.copy(current = null)
        }

        override suspend fun finish(workout: Workout) {
            check(!finishError)
            data.value = data.value.copy(current = null, history = listOf(workout))
        }
    }

    private fun scenario(block: suspend TestScope.(Store, WorkoutViewModel) -> Unit) =
        runTest {
            Dispatchers.setMain(StandardTestDispatcher(testScheduler))
            val store = Store()
            val vm = WorkoutViewModel(store)
            try {
                block(store, vm)
            } finally {
                vm.viewModelScope.cancel()
                Dispatchers.resetMain()
            }
        }

    @Test fun failedOldWriteCannotReplaceNewerInput() =
        scenario { store, vm ->
            runCurrent()
            val gate = CompletableDeferred<Unit>()
            var attempts = 0
            store.write = {
                if (++attempts == 1) {
                    gate.await()
                    error("old write")
                }
                store.commit(it)
            }
            vm.create()
            runCurrent()
            vm.change { it.copy(name = "A") }
            vm.change { it.copy(name = "AB") }
            runCurrent()
            assertEquals(1, attempts)
            gate.complete(Unit)
            runCurrent()
            assertEquals(2, attempts)
            assertEquals(
                "AB",
                store.data.value.current
                    ?.name,
            )
            assertEquals(SaveStatus.Ready, vm.saveStatus.value)
            assertEquals(
                "AB",
                vm.data.value
                    ?.current
                    ?.name,
            )
        }

    @Test fun failedSaveKeepsDraftAcrossOtherRoomChangesAndRetry() =
        scenario { store, vm ->
            runCurrent()
            store.write = { error("full") }
            vm.create()
            runCurrent()
            val draft = requireNotNull(vm.data.value?.current)
            store.data.value = TrainingData(templates = listOf(draft.asPlan()))
            runCurrent()
            assertEquals(SaveStatus.Unsaved, vm.saveStatus.value)
            assertEquals(draft, vm.data.value?.current)
            store.write = { store.commit(it) }
            vm.retrySave()
            runCurrent()
            assertEquals(draft, store.data.value.current)
            assertEquals(SaveStatus.Ready, vm.saveStatus.value)
        }

    @Test fun lateSnapshotDoesNotRollBackLatestDraft() =
        scenario { store, vm ->
            runCurrent()
            store.write = {}
            vm.create()
            val draft = requireNotNull(vm.data.value?.current)
            runCurrent()
            vm.change { it.copy(name = "Последняя") }
            runCurrent()
            store.commit(draft)
            runCurrent()
            assertEquals(
                "Последняя",
                vm.data.value
                    ?.current
                    ?.name,
            )
        }

    @Test fun failedFinishPreservesActiveSessionAndSuccessIsDeliveredOnce() =
        scenario { store, vm ->
            val active =
                Workout(
                    name = "A",
                    startedAt = 1,
                    lifts =
                        listOf(Lift(exerciseId = "bench", sets = listOf(LiftSet(done = true)))),
                )
            store.commit(active)
            val messages = mutableListOf<String>()
            vm.messages.onEach { messages += it }.launchIn(backgroundScope)
            runCurrent()
            store.finishError = true
            vm.close(true)
            runCurrent()
            assertEquals(active, vm.data.value?.current)
            store.finishError = false
            vm.close(true)
            vm.close(true)
            runCurrent()
            assertNull(vm.data.value?.current)
            assertEquals(
                active.id,
                store.data.value.history
                    .single()
                    .id,
            )
            assertEquals(1, messages.count { it.contains("сохранена в истории") })
            assertTrue(vm.messages.replayCache.isEmpty())
        }

    @Test fun simultaneousWatchChangeWinsOverStaleDraft() =
        scenario { store, vm ->
            val active = Workout(name = "A", startedAt = 1, lifts = listOf(Lift(exerciseId = "squat")))
            store.commit(active)
            runCurrent()
            val updated =
                active.toggleSet(
                    active.lifts
                        .single()
                        .sets
                        .single()
                        .id,
                    1000,
                )
            store.concurrent = updated
            vm.change { it.copy(name = "B") }
            runCurrent()
            assertEquals(updated, vm.data.value?.current)
            assertEquals(SaveStatus.Ready, vm.saveStatus.value)
        }

    @Test fun failedLoadCanRestart() =
        scenario { store, vm ->
            store.seedError = true
            runCurrent()
            assertTrue(vm.failed.value)
            store.seedError = false
            vm.load()
            runCurrent()
            assertFalse(vm.failed.value)
            assertNotNull(vm.data.value)
        }
}
