package com.example.pulsetrack

import com.example.pulsetrack.home.Section
import javax.inject.Inject

class AppNavigation
    @Inject
    constructor() {
        val start = Section.Overview
        val tabs = Section.entries

        fun route(section: Section): String =
            when (section) {
                Section.Overview -> "overview"
                Section.Workouts -> "workouts"
                Section.Statistics -> "statistics"
                Section.Settings -> "settings"
            }
    }
