package com.example.pulsetrack

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import java.time.LocalDate
import org.junit.Rule
import org.junit.Test

class AnalyticsTest {
    @get:Rule val compose = createAndroidComposeRule<MainActivity>()

    private fun node(tag: String): SemanticsNodeInteraction {
        compose.waitUntil(8000) { compose.onAllNodesWithTag(tag).fetchSemanticsNodes(atLeastOneRootRequired = false).isNotEmpty() }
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
