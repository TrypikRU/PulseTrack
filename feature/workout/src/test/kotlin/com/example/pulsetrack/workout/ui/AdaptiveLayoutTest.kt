package com.example.pulsetrack.workout.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AdaptiveLayoutTest {
    @Test fun splitUsesContentWidthAfterNavigationAndPadding() {
        assertFalse(fitsTwoColumns(320f, 1f))
        assertFalse(fitsTwoColumns(659f, 1f))
        assertTrue(fitsTwoColumns(660f, 1f))
        assertTrue(fitsTwoColumns(1024f, 1f))
    }

    @Test fun largerTypeRequiresMoreRoomButSmallerTypeKeepsMinimumWidth() {
        assertFalse(fitsTwoColumns(630f, .85f))
        assertFalse(fitsTwoColumns(800f, 1.5f))
        assertTrue(fitsTwoColumns(980f, 1.5f))
    }

    @Test fun chartReservesSpaceForLabelsOnShortScreensAndCapsGrowthOnTablets() {
        assertEquals(136f, plotHeightDp(240f, 1f), .01f)
        assertEquals(210f, plotHeightDp(500f, 1f), .01f)
        assertEquals(260f, plotHeightDp(1024f, 1f), .01f)
        assertEquals(240f, plotHeightDp(240f, 2f), .01f)
    }
}
