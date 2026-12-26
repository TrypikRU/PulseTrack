package com.example.pulsetrack

import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import com.example.pulsetrack.workout.*
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test

class TrainingFlowTest {
    @get:Rule val compose = createAndroidComposeRule<MainActivity>()

    private fun node(tag: String): SemanticsNodeInteraction {
        compose.waitUntil(8000) {
            compose.onAllNodesWithTag(tag).fetchSemanticsNodes().isNotEmpty()
        }
        return compose.onNodeWithTag(tag)
    }

    private fun click(tag: String) { node(tag).performClick() }

    @Test fun planToHistory() {
        // Never create example workouts in the user's database.
        assumeTrue(compose.activity.packageName.endsWith(".uitest"))
        val store = compose.activity.store
        click("tab/workouts")
        click("openWorkout")
        node("workoutName").performTextReplacement("Грудь")
        click("addExercise")
        node("search").performTextReplacement("жим штанги лежа")
        click("exercise/bench-press")
        click("editSet-0-0")
        node("setReps").performTextReplacement("8")
        node("setWeight").performTextReplacement("42,5")
        click("confirmSet")
        click("addSet-0")
        node("saveTemplate").performScrollTo().performClick()
        click("confirmWorkout")
        click("startWorkout")
        click("toggleSet-0-0")
        node("skipRest").assertIsDisplayed()
        compose.activityRule.scenario.recreate()
        node("toggleSet-0-0").assertIsOn()
        node("skipRest").assertIsDisplayed()
        click("finishWorkout")
        click("confirmWorkout")
        val saved = runBlocking {
            withTimeout(8000) { store.data.first { it.history.isNotEmpty() } }
        }
        assertNull(saved.current)
        assertEquals(340.0, saved.history.first().volumeKg, 0.001)
        assertEquals(2, saved.history.first().totalSets)
        assertEquals(0, saved.templates.single().completedSets)
        node("templateCard").performScrollTo().performClick()
        click("usePlan")
        node("startWorkout").assertIsEnabled()
        node("workoutName").assertTextContains("Грудь")
        click("startWorkout")
        node("toggleSet-0-0").assertIsOff()
        click("toggleSet-0-0")
        runBlocking {
            withTimeout(8000) { store.data.first { it.current?.completedSets == 1 } }
        }
    }

    @Test fun createAndFavoriteExercise() {
        assumeTrue(compose.activity.packageName.endsWith(".uitest"))
        val store = compose.activity.store
        click("tab/workouts")
        click("catalog")
        click("newExercise")
        node("exerciseName").performTextReplacement("Тяга с резинкой")
        click("createExercise")
        val item = runBlocking {
            withTimeout(8000) { store.data.first { data -> data.exercises.any { it.custom } } }
        }.exercises.first { it.custom }
        click("favorite/${item.id}")
        compose.onNodeWithText("★ Избранное").performClick()
        node("exercise/${item.id}").performClick()
        compose.onNodeWithText("История подходов").assertIsDisplayed()
        assertTrue(runBlocking { store.data.first().exercises.first { it.id == item.id }.favorite })
    }
}
