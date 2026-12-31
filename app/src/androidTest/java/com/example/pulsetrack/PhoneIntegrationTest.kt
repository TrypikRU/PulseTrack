package com.example.pulsetrack

import android.Manifest
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.widget.FrameLayout
import android.widget.TextView
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.core.view.descendants
import androidx.glance.appwidget.compose
import com.example.pulsetrack.workout.Lift
import com.example.pulsetrack.workout.Workout
import com.example.pulsetrack.workout.toggleSet
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test

class PhoneIntegrationTest {
    @get:Rule val ui = createAndroidComposeRule<MainActivity>()

    @Test fun widgetAndShortcut() {
        val app = ui.activity.application
        assumeTrue(app.packageName.endsWith(".uitest"))
        for (size in listOf(DpSize(160.dp, 110.dp), DpSize(300.dp, 160.dp))) {
            val remote = runBlocking { WorkoutWidget().compose(app, size = size) }
            ui.runOnUiThread {
                val root = FrameLayout(app)
                val view = remote.apply(app, root)
                root.addView(view)
                assertTrue(gridTexts(root).any { it.contains("За неделю") })
            }
        }
        val activity = ui.activity
        ui.runOnUiThread {
            activity.startActivity(Intent(activity, MainActivity::class.java).setAction(OPEN_WORKOUTS))
        }
        ui.waitUntil(8000) { ui.onAllNodesWithTag("screen/workouts").fetchSemanticsNodes().isNotEmpty() }
        ui.onNodeWithTag("tab/workouts").assertIsSelected()
    }

    private fun gridTexts(root: FrameLayout) = root.descendants.filterIsInstance<TextView>().map { it.text }

    @Test fun settingsSurviveRotation() {
        assumeTrue(ui.activity.packageName.endsWith(".uitest"))
        ui.onNodeWithTag("tab/settings").performClick()
        ui.onNodeWithText("Дни тренировок").performScrollTo().assertIsDisplayed()
        val previous = ui.activity.requestedOrientation
        try {
            ui.activityRule.scenario.onActivity { it.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE }
            ui.waitUntil(10000) {
                ui.activity.resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
            }
            ui.onNodeWithTag("tab/settings").assertIsSelected()
            ui.onNodeWithText("Сигнал в конце отдыха").performScrollTo().assertIsDisplayed()
        } finally {
            ui.activityRule.scenario.onActivity { it.requestedOrientation = previous }
        }
    }

    @Test fun restAlertAndCancellation() =
        runBlocking {
            val app = ui.activity.application as PulseTrackApplication
            assumeTrue(app.packageName.endsWith(".uitest"))
            assumeTrue(
                app.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED,
            )
            val manager = app.alertManager
            assertNotNull(manager.getNotificationChannel("Training"))
            assertNotNull(manager.getNotificationChannel("Rest"))
            val plan = app.reminderPlan()
            val previous =
                app.workouts.data
                    .first()
                    .current
            val active =
                Workout(
                    name = "Тест",
                    startedAt = System.currentTimeMillis(),
                    lifts = listOf(Lift(exerciseId = "squat", restSeconds = 2)),
                )
            val set =
                active.lifts
                    .single()
                    .sets
                    .single()
                    .id
            try {
                app.saveReminderPlan(ReminderPlan(rest = true))
                app.workouts.seed()
                app.workouts.saveCurrent(active.toggleSet(set, System.currentTimeMillis()))
                ui.waitUntil(8000) { manager.activeNotifications.any { it.notification.channelId == "Rest" } }
                app.workouts.discardCurrent()
                ui.waitUntil(5000) { manager.activeNotifications.none { it.notification.channelId == "Rest" } }
            } finally {
                app.saveReminderPlan(plan)
                if (previous != null) app.workouts.saveCurrent(previous) else app.workouts.discardCurrent()
            }
        }
}
