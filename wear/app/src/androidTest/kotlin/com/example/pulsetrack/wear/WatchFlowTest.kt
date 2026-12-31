package com.example.pulsetrack.wear

import android.os.ParcelFileDescriptor
import android.os.PowerManager
import android.view.WindowManager
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.platform.app.InstrumentationRegistry
import com.example.pulsetrack.watch.Frame
import com.example.pulsetrack.watch.WatchLink
import com.example.pulsetrack.workout.Workout
import com.example.pulsetrack.workout.completedSets
import com.example.pulsetrack.workout.toggleSet
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds

class WatchFlowTest {
    @get:Rule val ui = createAndroidComposeRule<MainActivity>()

    // Run only with an isolated companion installed and an explicit opt-in.
    @Test fun pairedWorkout() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("paired") == "true")
        val app = ui.activity.application as WearApp
        require(app.packageName.endsWith(".uitest"))
        val activity = ui.activity
        ui.runOnUiThread { activity.window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) }
        // A cold instrumentation start can outlast the display timeout on the watch.
        val power = requireNotNull(activity.getSystemService(PowerManager::class.java))
        if (!power.isInteractive) {
            val automation = InstrumentationRegistry.getInstrumentation().uiAutomation
            ParcelFileDescriptor
                .AutoCloseInputStream(automation.executeShellCommand("input keyevent KEYCODE_WAKEUP"))
                .use { check(it.readBytes().isEmpty()) { "Unexpected output from wake command" } }
        }
        ui.waitUntil(15_000) { power.isInteractive && activity.hasWindowFocus() }
        val controller = app.controller
        val link = WatchLink(app, app.getString(R.string.phone_capability))
        ui.waitUntil(45_000) { controller.state.value.connected }
        if (controller.state.value.workout
                ?.finishedAt != null
        ) {
            click("watchDismiss")
            ui.waitUntil(5000) { controller.state.value.workout == null }
        }
        if (controller.state.value.workout == null) controller.start()
        ui.waitUntil(30_000) { controller.state.value.let { it.workout != null && it.pending == 0 } }
        val id =
            controller.state.value.workout!!
                .id
        assertEquals(id, runBlocking { link.frame() }?.plan?.current?.id)
        click("watchResume")
        click("watchComplete")
        click("watchSkip")
        controller.sample(id, System.currentTimeMillis(), 108)
        ui.waitUntil(45_000) {
            controller.state.value.let {
                it.pending == 0 &&
                    it.average == 108 &&
                    it.workout?.restUntil == null
            }
        }
        val current = runBlocking { link.frame() }?.plan?.current
        assertEquals(1, current?.completedSets)
        assertNull(current?.restUntil)
        click("watchFinish")
        click("watchConfirm")
        ui.waitUntil(45_000) { controller.state.value.let { it.workout?.finishedAt != null && it.pending == 0 } }
        assertEquals(id, runBlocking { link.frame() }?.plan?.latest?.id)
        assertNull(controller.state.value.conflict)
        ui.onNodeWithTag("watchDismiss").assertExists()
        runBlocking { verifyLateFinish(link, requireNotNull(current)) }
    }

    // Send a divergent offline result through the real Data Layer after the phone has archived the session.
    private suspend fun verifyLateFinish(
        link: WatchLink,
        active: Workout,
    ) {
        val sets = active.lifts.first().sets
        val extra = sets.first { !it.done }
        val now = System.currentTimeMillis()
        val offline = Journal(active.toggleSet(extra.id, now)).finish(now)
        val command = offline.queue.single()
        withTimeout(45.seconds) {
            while (link.command() != null) delay(200.milliseconds)
            try {
                link.publish(command)
                var response: Frame?
                do {
                    delay(200.milliseconds)
                    response = link.frame()
                } while (response?.receipt?.id != command.id)
                assertEquals(active.id, response.plan.latest?.id)
                assertEquals(1, response.plan.latest?.completedSets)
                val result = offline.receive(response)
                assertTrue(result.queue.isEmpty())
                assertNotNull(result.warning)
                assertEquals(2, result.workout?.completedSets)
            } finally {
                link.publish(null)
            }
        }
    }

    private fun click(tag: String) {
        ui.waitUntil(5000) {
            ui.onAllNodesWithTag(tag).fetchSemanticsNodes(atLeastOneRootRequired = false).isNotEmpty()
        }
        ui.onNodeWithTag(tag).performScrollTo().performClick()
    }
}
