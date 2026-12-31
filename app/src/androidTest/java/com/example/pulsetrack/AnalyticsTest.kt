package com.example.pulsetrack

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasAnyDescendant
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.test.swipeRight
import org.junit.Rule
import org.junit.Test
import java.time.LocalDate

class AnalyticsTest {
    @get:Rule val compose = createAndroidComposeRule<MainActivity>()

    private fun node(tag: String): SemanticsNodeInteraction {
        compose.waitUntil(8000) {
            compose.onAllNodesWithTag(tag).fetchSemanticsNodes(atLeastOneRootRequired = false).isNotEmpty()
        }
        return compose.onNodeWithTag(tag)
    }

    @Test fun graphAndCalendar() {
        node("rings").assertIsDisplayed()
        node("weekday-2").performScrollTo().performClick()
        node("tab/statistics").performClick()
        node("period/Week").performClick()
        node("compare").performClick()
        node("trendPlot").performScrollTo().performTouchInput { click(center) }
        node("pointInfo").performScrollTo().assertIsDisplayed()
        node("zoom").performScrollTo().performClick()
        node("resetZoom").assertTextContains("2", substring = true)
        node("trendPlot").performScrollTo().performTouchInput { swipeLeft() }
        node("interval").performScrollTo().performClick()
        node("trendPlot").performScrollTo().performTouchInput {
            click(Offset(width * .12f, centerY))
            advanceEventTime(350)
            click(Offset(width * .91f, centerY))
        }
        node("pointInfo").assert(hasAnyDescendant(hasText("—", substring = true)))
        node("calendar").performClick()
        node("calendarWeek").performClick()
        node("calendarDay-${LocalDate.now()}").assertIsSelected()
        node("calendarPager").performTouchInput { swipeRight() }
        node("calendarDay-${LocalDate.now().minusWeeks(1)}").assertIsSelected()
        node("calendarToday").performClick()
        node("calendarMonth").performClick()
        node("calendarDay-${LocalDate.now()}").assertIsSelected()
        node("charts").performClick()
        node("period/Week").assertIsSelected()
        node("compare").assertIsOn()
    }
}
