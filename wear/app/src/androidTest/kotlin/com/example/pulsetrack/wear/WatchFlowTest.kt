package com.example.pulsetrack.wear

import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import com.example.pulsetrack.watch.WatchLink
import com.example.pulsetrack.workout.completedSets
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test

class WatchFlowTest {
    @get:Rule val ui = createAndroidComposeRule<MainActivity>()

    // Run only with an isolated companion installed and an explicit opt-in.
    @Test fun pairedWorkout() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("paired") == "true")
        val app = ui.activity.application as WearApp
        require(app.packageName.endsWith(".uitest"))
        val activity = ui.activity
        ui.runOnUiThread { activity.window.addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) }
        val controller = app.controller
        val link = WatchLink(app, "pulsetrack_phone")
        ui.waitUntil(45_000) { controller.state.value.connected }
        if (controller.state.value.workout?.finishedAt != null) {
            click("watchDismiss")
            ui.waitUntil(5000) { controller.state.value.workout == null }
        }
        if (controller.state.value.workout == null) controller.start()
        ui.waitUntil(30_000) { controller.state.value.let { it.workout != null && it.pending == 0 } }
        val id = controller.state.value.workout!!.id
        assertEquals(id, runBlocking { link.frame() }?.plan?.current?.id)
        click("watchResume")
        click("watchComplete")
        click("watchSkip")
        controller.sample(id, System.currentTimeMillis(), 108)
        ui.waitUntil(45_000) { controller.state.value.let { it.pending == 0 && it.average == 108 && it.workout?.restUntil == null } }
        val current = runBlocking { link.frame() }?.plan?.current
        assertEquals(1, current?.completedSets)
        assertNull(current?.restUntil)
        click("watchFinish")
        click("watchConfirm")
        ui.waitUntil(45_000) { controller.state.value.let { it.workout?.finishedAt != null && it.pending == 0 } }
        assertEquals(id, runBlocking { link.frame() }?.plan?.latest?.id)
        ui.onNodeWithTag("watchDismiss").assertExists()
    }

    private fun click(tag: String) {
        ui.waitUntil(5000) {
            ui.onAllNodesWithTag(tag).fetchSemanticsNodes(atLeastOneRootRequired = false).isNotEmpty()
        }
        ui.onNodeWithTag(tag).performScrollTo().performClick()
    }
}
