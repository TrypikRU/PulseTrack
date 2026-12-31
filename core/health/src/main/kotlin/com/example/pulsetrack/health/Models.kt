package com.example.pulsetrack.health

import java.time.LocalDate

enum class ActivityKind { STRENGTH, GENERAL, OTHER, UNKNOWN }

enum class Confidence { HIGH, MEDIUM, LOW }

enum class Metric { SESSION, HEART, STEPS, ACTIVE, TOTAL }

enum class Availability { READY, UPDATE, UNAVAILABLE }

data class Access(
    val availability: Availability,
    val granted: Set<Metric> = emptySet(),
)

data class Pulse(
    val time: Long,
    val bpm: Int,
)

// Epoch milliseconds. offsetSeconds preserves the original wall clock when supplied.
data class Reading(
    val id: String,
    val metric: Metric,
    val origin: String,
    val device: String?,
    val start: Long,
    val end: Long,
    val offsetSeconds: Int?,
    val value: Double = 0.0,
    val title: String = "",
    val samples: List<Pulse> = emptyList(),
    @androidx.room.ColumnInfo(defaultValue = "'UNKNOWN'")
    val activity: ActivityKind = ActivityKind.UNKNOWN,
)

interface HealthSource {
    suspend fun access(): Access

    suspend fun read(
        metric: Metric,
        from: Long,
        until: Long,
    ): List<Reading>
}

data class Indicators(
    val steps: Long? = null,
    val activeKcal: Double? = null,
    val totalKcal: Double? = null,
    val pulse: List<Pulse> = emptyList(),
    val stepsEstimated: Boolean = false,
    val backgroundPulseCount: Int = 0,
    val energyEstimated: Boolean = false,
)

data class DaySummary(
    val date: LocalDate,
    val indicators: Indicators,
)

data class LocalSession(
    val id: String,
    val name: String,
    val start: Long,
    val end: Long,
)

data class Comparison(
    val local: LocalSession,
    val confidence: Confidence,
    val startDeltaMs: Long,
    val endDeltaMs: Long,
    val overlapPercent: Int,
    val durationDifferencePercent: Int,
    val suggested: Boolean,
)

data class ImportedSession(
    val record: Reading,
    val indicators: Indicators,
    val linked: LocalSession? = null,
    val suggestions: List<Comparison> = emptyList(),
    val nearest: Comparison? = null,
    val canLink: Boolean = false,
)

data class HealthState(
    val access: Access? = null,
    val demo: Boolean = false,
    val busy: Boolean = false,
    val message: String? = null,
    val lastImport: Long? = null,
    val importedAt: Map<Metric, Long> = emptyMap(),
    val counts: Map<Metric, Int> = emptyMap(),
    val devices: List<String> = emptyList(),
    val days: List<DaySummary> = emptyList(),
    val sessions: List<ImportedSession> = emptyList(),
    val available: List<LocalSession> = emptyList(),
)
