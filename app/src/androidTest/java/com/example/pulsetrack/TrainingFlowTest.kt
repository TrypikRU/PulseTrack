package com.example.pulsetrack

import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsNotFocused
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.test.swipeRight
import com.example.pulsetrack.workout.completedSets
import com.example.pulsetrack.workout.totalSets
import com.example.pulsetrack.workout.volumeKg
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import kotlin.time.Duration.Companion.seconds

class TrainingFlowTest {
    @get:Rule val compose = createAndroidComposeRule<MainActivity>()

    private fun node(tag: String): SemanticsNodeInteraction {
        compose.waitUntil(8000) {
            compose.onAllNodesWithTag(tag).fetchSemanticsNodes(atLeastOneRootRequired = false).isNotEmpty()
        }
        return compose.onNodeWithTag(tag)
    }

    private fun click(tag: String) {
        node(tag).performClick()
    }

    @Test fun rapidCatalogInputKeepsOnlyLatestQueryAfterRotation() {
        click("tab/workouts")
        click("catalog")
        node("search").performTextReplacement("жим")
        node("search").performTextReplacement("жим штанги лежа")
        node("search").performTextReplacement("приседания")
        node("exercise/squat").assertIsDisplayed()
        compose.onNodeWithTag("exercise/bench-press").assertDoesNotExist()
        compose.activityRule.scenario.recreate()
        node("search").assertTextContains("приседания")
        node("exercise/squat").assertIsDisplayed()
        node("search").performTextReplacement("нет такого упражнения")
        compose.waitUntil(8000) {
            compose.onAllNodesWithText("Сбросить фильтры").fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithText("Сбросить фильтры").performClick()
        node("exercise/lunge").assertIsDisplayed()
    }

    @Test fun outsideTapClearsFieldInScreenAndDialog() {
        click("tab/workouts")
        click("catalog")
        node("search").performTouchInput { click() }
        node("search").assertIsFocused()
        compose.onNodeWithText("Упражнения").performTouchInput { click() }
        node("search").assertIsNotFocused()
        node("search").performTouchInput { click() }
        node("newExercise").performTouchInput { click() }
        node("exerciseName").performTouchInput { click() }
        node("exerciseName").assertIsFocused()
        compose.onNodeWithText("Своё упражнение").performTouchInput { click() }
        node("exerciseName").assertIsNotFocused()
    }

    @Test fun planToHistory() {
        // Never create example workouts in the user's database.
        assumeTrue(compose.activity.packageName.endsWith(".uitest"))
        val store = compose.activity.store
        saveBenchPressPlan()
        verifySetAndRestAfterRecreation()
        click("finishWorkout")
        click("confirmWorkout")
        val saved =
            runBlocking {
                withTimeout(
                    8.seconds,
                ) { store.data.first { it.current == null && it.history.firstOrNull()?.name == "Грудь" } }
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
        click("expandExercise-0")
        click("addExercise")
        node("search").performTextReplacement("Приседания")
        click("exercise/squat")
        val source = node("dragExercise-0")
        val delta =
            node("dragExercise-1")
                .fetchSemanticsNode()
                .boundsInRoot.center.y -
                source
                    .fetchSemanticsNode()
                    .boundsInRoot.center.y
        source.performTouchInput { swipe(center, center.copy(y = center.y + delta + 60f), 500) }
        node("expandExercise-0").assertTextContains("Приседания", substring = true)
        click("toggleSet-0-0")
        runBlocking {
            withTimeout(8.seconds) { store.data.first { it.current?.completedSets == 1 } }
        }
    }

    private fun saveBenchPressPlan() {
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
    }

    private fun verifySetAndRestAfterRecreation() {
        click("startWorkout")
        node("swipeSet-0-0").performTouchInput { swipeRight() }
        node("restProgress").assertIsDisplayed()
        node("toggleSet-0-0").assertIsOn()
        node("swipeSet-0-0").performTouchInput { swipeLeft() }
        node("toggleSet-0-0").assertIsOff()
        click("toggleSet-0-0")
        node("skipRest").assertIsDisplayed()
        compose.activityRule.scenario.recreate()
        node("toggleSet-0-0").assertIsOn()
        node("skipRest").assertIsDisplayed()
    }

    @Test fun createAndFavoriteExercise() {
        assumeTrue(compose.activity.packageName.endsWith(".uitest"))
        val store = compose.activity.store
        click("tab/workouts")
        click("catalog")
        click("newExercise")
        val name = "Тяга с резинкой"
        node("exerciseName").performTextReplacement(name)
        click("createExercise")
        val item =
            runBlocking {
                withTimeout(8.seconds) {
                    store.data.first { data ->
                        data.exercises.any { it.custom && it.name == name }
                    }
                }
            }.exercises.single { it.custom && it.name == name }
        click("favorite/${item.id}")
        compose.onNodeWithText("★ Избранное").performClick()
        node("exercise/${item.id}").performClick()
        compose.onNodeWithText("История подходов").assertIsDisplayed()
        assertTrue(
            runBlocking {
                store.data
                    .first()
                    .exercises
                    .first { it.id == item.id }
                    .favorite
            },
        )
    }
}
