package com.example.pulsetrack

import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performScrollToNode
import com.example.pulsetrack.workout.Workout
import kotlinx.coroutines.runBlocking
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test

class HealthScreenTest {
    @get:Rule val compose = createAndroidComposeRule<MainActivity>()

    private fun waitFor(tag: String): SemanticsNodeInteraction {
        compose.waitUntil(8000) {
            compose.onAllNodesWithTag(tag).fetchSemanticsNodes(atLeastOneRootRequired = false).isNotEmpty()
        }
        return compose.onNodeWithTag(tag)
    }

    private fun tap(tag: String) {
        waitFor(tag).performScrollTo().performClick()
    }

    @Test fun demoLinksAndUnlinksWithoutRequestingReadAccess() {
        assumeTrue(compose.activity.packageName.endsWith(".uitest"))
        val now = System.currentTimeMillis()
        val store = compose.activity.store
        val earlier = Workout(name = "Вчера", startedAt = now - 87300000, finishedAt = now - 86400000)
        runBlocking {
            store.finish(earlier)
            store.finish(Workout(name = "Демо", startedAt = now - 900000, finishedAt = now))
        }
        tap("healthOpen")
        tap("healthDemo")
        waitFor("healthDemo").assertIsOn()
        tap("healthImport")
        compose.waitUntil(8000) {
            compose.onAllNodesWithText("Тренировки · 1").fetchSemanticsNodes().isNotEmpty()
        }
        waitFor("healthList").performScrollToNode(hasTestTag("healthDetails"))
        tap("healthDetails")
        tap("healthLink")
        waitFor("healthCancelLink").performClick()
        waitFor("healthLink").assertIsEnabled()
        tap("healthManual")
        waitFor("healthChoose/${earlier.id}").performClick()
        compose.onNodeWithText("Эта пара не соответствует", substring = true).assertExists()
        waitFor("healthConfirmLink").performClick()
        waitFor("healthUnlink").assertIsEnabled()
        compose.activityRule.scenario.recreate()
        waitFor("healthList").performScrollToNode(hasTestTag("healthDetails"))
        tap("healthUnlink")
        waitFor("healthLink").assertIsEnabled()
        tap("healthLink")
        waitFor("healthConfirmLink").performClick()
        tap("healthUnlink")
        waitFor("healthLink").assertIsEnabled()
        waitFor("healthList").performScrollToIndex(0)
        tap("healthDemo")
        waitFor("healthDemo").assertIsOff()
        compose.onNodeWithText("Силовая · демо").assertDoesNotExist()
    }
}
