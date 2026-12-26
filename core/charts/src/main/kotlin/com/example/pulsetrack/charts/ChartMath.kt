package com.example.pulsetrack.charts

import kotlin.math.*
import java.math.BigDecimal

/** Index coordinates are fractional while panning and zooming. */
data class Viewport(val start: Double, val end: Double) {
    init { require(end > start) }

    fun x(index: Double, width: Float) = ((index - start) * width / (end - start)).toFloat()
    fun index(x: Float, width: Float) = start + (end - start) * (x / width.coerceAtLeast(1f)).coerceIn(0f, 1f)
    fun nearest(x: Float, width: Float) = index(x, width).roundToInt().coerceIn(ceil(start).toInt(), floor(end).toInt())

    fun transform(anchor: Float, pan: Float, zoom: Float, width: Float, lastIndex: Int): Viewport {
        val full = lastIndex.toDouble().coerceAtLeast(1.0)
        val span = ((end - start) / zoom.coerceAtLeast(0.01f)).coerceIn(min(2.0, full), full)
        val left = index(anchor, width) - (anchor + pan) * span / width.coerceAtLeast(1f)
        val clipped = left.coerceIn(0.0, full - span)
        return Viewport(clipped, clipped + span)
    }
}

data class Axis(val step: Double, val divisions: Int) {
    val top = step * divisions
    fun y(value: Double, height: Float) = ((1 - value / top) * height).toFloat()
    fun label(line: Int): String {
        val v = BigDecimal.valueOf(step).multiply(line.toBigDecimal())
        return if (v >= BigDecimal(1000)) v.movePointLeft(3).stripTrailingZeros().toPlainString().replace('.', ',') + "к"
        else v.stripTrailingZeros().toPlainString().replace('.', ',')
    }
}

fun axisFor(maximum: Double, integer: Boolean = false): Axis {
    require(maximum.isFinite() && maximum >= 0)
    val raw = (maximum / 4).coerceAtLeast(if (integer) 1.0 else 0.01)
    val unit = 10.0.pow(floor(log10(raw)))
    val step = listOf(1.0, 2.0, 2.5, 5.0, 10.0).map { it * unit }
        .first { it >= raw && (!integer || it % 1.0 == 0.0) }
    return Axis(step, ceil(maximum / step).toInt().coerceAtLeast(1))
}

/** Preserve the endpoints and both extremes in every bucket, in original order. */
fun sampleIndices(values: List<Double>, range: IntRange, limit: Int): List<Int> {
    require(limit >= 4)
    if (range.isEmpty() || range.last - range.first + 1 <= limit) return range.toList()
    val count = (limit - 2) / 2
    val size = range.last - range.first - 1
    return buildList {
        add(range.first)
        repeat(count) { bucket ->
            val start = range.first + 1 + (bucket.toLong() * size / count).toInt()
            val until = range.first + 1 + ((bucket + 1L) * size / count).toInt()
            var low = start
            var high = start
            for (i in start until until) {
                if (values[i] < values[low]) low = i
                if (values[i] > values[high]) high = i
            }
            add(min(low, high))
            if (low != high) add(max(low, high))
        }
        add(range.last)
    }
}
