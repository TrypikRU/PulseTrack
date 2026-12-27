package com.example.pulsetrack.health

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlin.math.abs
import kotlin.math.roundToInt

internal const val SAMSUNG = "com.sec.android.app.shealth"
internal const val DEMO = "demo"

internal fun Reading.canLink(demo: Boolean) =
    metric == Metric.SESSION && end > start && origin == (if (demo) DEMO else SAMSUNG)

fun compareSession(record: Reading, local: LocalSession): Comparison {
    val startDelta = local.start - record.start
    val endDelta = local.end - record.end
    val duration = record.end - record.start
    val localDuration = local.end - local.start
    val longest = maxOf(duration, localDuration, 1L)
    val common = (minOf(record.end, local.end) - maxOf(record.start, local.start)).coerceAtLeast(0)
    val overlap = common.toDouble() / longest
    val difference = abs(duration - localDuration).toDouble() / longest
    val suggested = (record.activity == ActivityKind.STRENGTH || record.activity == ActivityKind.GENERAL) &&
        abs(startDelta) <= 300_000 && abs(endDelta) <= 300_000 && overlap >= 0.25
    val confidence = when {
        !suggested -> Confidence.LOW
        record.activity == ActivityKind.STRENGTH && overlap >= 0.8 && difference <= 0.2 -> Confidence.HIGH
        overlap >= 0.5 -> Confidence.MEDIUM
        else -> Confidence.LOW
    }
    return Comparison(local, confidence, startDelta, endDelta, (overlap * 100).toInt(),
        (difference * 100).roundToInt(), suggested)
}

private val byCloseness = compareBy<Comparison> { it.confidence }
    .thenByDescending { it.overlapPercent }
    .thenBy { abs(it.startDeltaMs) + abs(it.endDeltaMs) }

internal fun Snapshot.summary(
    demo: Boolean, access: Access, history: List<LocalSession>, zone: ZoneId,
): HealthState {
    val allowed = access.granted
    val rows = records.filter { it.metric in allowed }.sortedBy { it.start }
    val sessions = rows.filter { it.metric == Metric.SESSION }
    val byId = history.associateBy { it.id }
    val saved = links.associateBy { it.sessionId }
    // Explicit links remain valid even if the user chose non-overlapping intervals.
    val active = sessions.mapNotNull { session ->
        val link = saved[session.id] ?: return@mapNotNull null
        val local = byId[link.workoutId] ?: return@mapNotNull null
        if (link.origin == session.origin && session.canLink(demo)) session.id to local else null
    }.toMap()
    val taken = active.values.mapTo(hashSetOf()) { it.id }
    val available = history.filter { it.id !in taken && it.end > it.start }.sortedByDescending { it.start }
    val imported = sessions.asReversed().map { session ->
        val linked = active[session.id]
        val canLink = session.canLink(demo) && linked == null
        val choices = if (canLink) available.map { compareSession(session, it) } else emptyList()
        val suggestions = choices.filter { it.suggested }.sortedWith(byCloseness).take(3)
        ImportedSession(session, rows.indicators(session.start, session.end, session), linked, suggestions,
            choices.minWithOrNull(byCloseness), canLink)
    }
    fun date(time: Long) = Instant.ofEpochMilli(time).atZone(zone).toLocalDate()
    val dates = sortedSetOf<LocalDate>()
    for (row in rows) {
        var day = date(row.start)
        val last = date(maxOf(row.start, row.end - 1))
        while (day <= last) {
            dates.add(day)
            day = day.plusDays(1)
        }
    }
    val days = dates.descendingSet().map { day ->
        val from = day.atStartOfDay(zone).toInstant().toEpochMilli()
        val until = day.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
        DaySummary(day, rows.indicators(from, until))
    }
    return HealthState(
        access = access, demo = demo, lastImport = stamps.maxOfOrNull { it.time },
        importedAt = stamps.associate { it.metric to it.time },
        counts = rows.groupingBy { it.metric }.eachCount(),
        devices = rows.mapNotNull { it.device }.distinct(),
        days = days, sessions = imported, available = available,
    )
}
