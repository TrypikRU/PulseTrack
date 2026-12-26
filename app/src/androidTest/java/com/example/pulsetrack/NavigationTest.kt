package com.example.pulsetrack

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import org.junit.Rule
import org.junit.Test

class NavigationTest {
    @get:Rule val compose = createAndroidComposeRule<MainActivity>()

    private fun checkSection(route: String) {
        compose.waitUntil(8000) {
            compose.onAllNodesWithTag("screen/$route").fetchSemanticsNodes(atLeastOneRootRequired = false).isNotEmpty()
        }
        compose.onNodeWithTag("tab/$route").assertIsSelected()
        compose.onNodeWithTag("screen/$route").assertIsDisplayed()
    }

    @Test fun tabsAndBack() {
        checkSection("overview")
        for (route in listOf("workouts", "statistics", "settings", "settings")) {
            compose.onNodeWithTag("tab/$route").performClick()
            checkSection(route)
        }
        compose.runOnIdle { compose.activity.onBackPressedDispatcher.onBackPressed() }
        checkSection("overview")
    }

    @Test fun keepsSectionOnRecreation() {
        compose.onNodeWithTag("tab/statistics").performClick()
        checkSection("statistics")
        compose.activityRule.scenario.recreate()
        checkSection("statistics")
    }
}
