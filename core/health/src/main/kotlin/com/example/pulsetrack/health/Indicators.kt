package com.example.pulsetrack.health

import java.util.TreeMap
import kotlin.math.abs
import kotlin.math.roundToLong

private const val MAX_GAP_MS = 60_000L
private const val MIN_GAP_MS = 5_000L
private const val MIN_SAMPLES_FOR_MEDIAN = 3
private const val TOLERANCE_DIVISOR = 10

internal fun List<Reading>.indicators(
    start: Long,
    end: Long,
    session: Reading? = null,
): Indicators {
    val rows =
        filter {
            it.start < end && it.end >= start && (session == null || it.origin == session.origin)
        }.sortedBy { it.start }
    val sessions = if (session != null) listOf(session) else rows.filter { it.metric == Metric.SESSION }
    val amounts = IntervalTotals(start, end)
    val training = mutableListOf<Reading>()
    val background = TreeMap<Long, Pulse>()
    for (record in rows) {
        when (record.metric) {
            Metric.SESSION -> Unit
            Metric.HEART ->
                if (sessions.any(record::matchesInterval)) {
                    training += record
                } else {
                    background.addSamples(record, start, end)
                }
            else -> amounts.add(record)
        }
    }
    val totals = amounts.totals
    val estimated = amounts.estimated
    val pulse = training.mergePulse(start, end, background)
    return Indicators(
        steps = totals[Metric.STEPS]?.roundToLong(),
        activeKcal = totals[Metric.ACTIVE],
        totalKcal = totals[Metric.TOTAL],
        pulse = pulse,
        stepsEstimated = Metric.STEPS in estimated,
        backgroundPulseCount = background.size,
        energyEstimated = Metric.ACTIVE in estimated || Metric.TOTAL in estimated,
    )
}

private fun List<Reading>.mergePulse(
    start: Long,
    end: Long,
    background: TreeMap<Long, Pulse>,
): List<Pulse> {
    // Remove only background points, never adjacent samples of a workout series.
    // Use the entire series to decide coverage even when midnight cuts it in two.
    val pulse = mutableListOf<Pulse>()
    for (record in this) {
        val radius = if (background.isEmpty()) 0L else record.samples.coverageRadius()
        for (sample in record.samples) {
            val time = sample.time
            if (time in start until end) pulse += sample
            if (radius == 0L) continue
            val next = background.ceilingKey(time - radius)
            if (next != null && next <= time + radius) background.subMap(next, true, time + radius, true).clear()
        }
    }
    pulse += background.values
    pulse.sortBy { it.time }
    // Compact the sorted list without a second index of every sample timestamp.
    var count = 0
    for (sample in pulse) {
        if (count == 0 || pulse[count - 1].time != sample.time) pulse[count++] = sample
    }
    pulse.subList(count, pulse.size).clear()

    return pulse
}

private fun Reading.matchesInterval(session: Reading): Boolean {
    val duration = session.end - session.start
    if (origin != session.origin || duration <= 0) return false
    val tolerance = minOf(MAX_GAP_MS, duration / TOLERANCE_DIVISOR)
    return abs(start - session.start) <= tolerance && abs(end - session.end) <= tolerance
}

// A typical sampling interval tolerates jitter. A long pause must not widen coverage.
private fun List<Pulse>.coverageRadius(): Long {
    if (size < MIN_SAMPLES_FOR_MEDIAN) return MIN_GAP_MS
    val times = LongArray(size) { this[it].time }.apply { sort() }
    val gaps = LongArray(size - 1) { times[it + 1] - times[it] }.apply { sort() }
    return gaps[(gaps.size - 1) / 2].coerceIn(MIN_GAP_MS, MAX_GAP_MS)
}

private fun TreeMap<Long, Pulse>.addSamples(
    record: Reading,
    start: Long,
    end: Long,
) {
    for (sample in record.samples) if (sample.time in start until end) put(sample.time, sample)
}

private class IntervalTotals(
    private val start: Long,
    private val end: Long,
) {
    private val covered = mutableMapOf<Metric, Long>()
    val totals = mutableMapOf<Metric, Double>()
    val estimated = mutableSetOf<Metric>()

    fun add(record: Reading) {
        val metric = record.metric
        // Count only the uncovered part of each interval, independently per metric.
        val left = maxOf(start, record.start, covered[metric] ?: start)
        val right = minOf(end, record.end)

        if (right > left) {
            if (left != record.start || right != record.end) estimated += metric
            val fraction = (right - left).toDouble() / (record.end - record.start)
            totals[metric] = (totals[metric] ?: 0.0) + record.value * fraction
            covered[metric] = right
        }
    }
}
