package com.example.pulsetrack.benchmark

import androidx.benchmark.macro.junit4.BaselineProfileRule
import org.junit.Rule
import org.junit.Test

class ProfileGenerator {
    @get:Rule val profile = BaselineProfileRule()

    @Test fun startup() =
        profile.collect(packageName = TARGET, includeInStartupProfile = true) {
            pressHome()
            overview()
        }

    @Test fun navigation() =
        profile.collect(packageName = TARGET) {
            pressHome()
            overview()
            explore()
        }
}
