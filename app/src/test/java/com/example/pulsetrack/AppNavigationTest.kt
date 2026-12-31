package com.example.pulsetrack

import com.example.pulsetrack.home.Section
import org.junit.Assert.assertEquals
import org.junit.Test

class AppNavigationTest {
    private val navigation = AppNavigation()

    @Test fun overviewIsTheFirstTabAndStartDestination() {
        assertEquals(Section.Overview, navigation.start)
        assertEquals(navigation.start, navigation.tabs.first())
    }

    @Test fun routesAreUniqueAndStableForSavedState() {
        assertEquals(
            listOf("overview", "workouts", "statistics", "settings"),
            navigation.tabs.map(navigation::route),
        )
    }
}
