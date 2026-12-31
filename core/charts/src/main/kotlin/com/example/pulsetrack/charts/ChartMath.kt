package com.example.pulsetrack.charts

import java.math.BigDecimal
import java.util.BitSet
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt

private const val MIN_ZOOM = 0.01f
private const val THOUSAND_DIGITS = 3
private val thousand = BigDecimal.TEN.pow(THOUSAND_DIGITS)
private const val TARGET_INTERVALS = 4
private const val MIN_STEP = 0.01
private const val MIN_SAMPLE_LIMIT = 4
private val tickFactors = listOf(1.0, 2.0, 2.5, 5.0, 10.0)

@PublishedApi internal const val MAX_GRID_CELLS = 16_777_216L

/** Index coordinates are fractional while panning and zooming. */
data class Viewport(
    val start: Double,
    val end: Double,
) {
    init {
        require(end > start)
    }

    fun x(
        index: Double,
        width: Float,
    ) = ((index - start) * width / (end - start)).toFloat()

    fun index(
        x: Float,
        width: Float,
    ) = start + (end - start) * (x / width.coerceAtLeast(1f)).coerceIn(0f, 1f)

    fun nearest(
        x: Float,
        width: Float,
    ) = index(x, width).roundToInt().coerceIn(ceil(start).toInt(), floor(end).toInt())

    fun transform(
        anchor: Float,
        pan: Float,
        zoom: Float,
        width: Float,
        lastIndex: Int,
    ): Viewport {
        val full = lastIndex.toDouble().coerceAtLeast(1.0)
        val span = ((end - start) / zoom.coerceAtLeast(MIN_ZOOM)).coerceIn(min(2.0, full), full)
        val left = index(anchor, width) - (anchor + pan) * span / width.coerceAtLeast(1f)
        val clipped = left.coerceIn(0.0, full - span)
        return Viewport(clipped, clipped + span)
    }
}

data class Axis(
    val step: Double,
    val divisions: Int,
) {
    val top = step * divisions

    fun y(
        value: Double,
        height: Float,
    ) = ((1 - value / top) * height).toFloat()

    fun label(line: Int): String {
        val v = BigDecimal.valueOf(step).multiply(line.toBigDecimal())
        return if (v >= thousand) {
            v
                .movePointLeft(THOUSAND_DIGITS)
                .stripTrailingZeros()
                .toPlainString()
                .replace('.', ',') + "к"
        } else {
            v.stripTrailingZeros().toPlainString().replace('.', ',')
        }
    }
}

fun axisFor(
    maximum: Double,
    integer: Boolean = false,
): Axis {
    require(maximum.isFinite() && maximum >= 0)
    val raw = (maximum / TARGET_INTERVALS).coerceAtLeast(if (integer) 1.0 else MIN_STEP)
    val unit = 10.0.pow(floor(log10(raw)))
    val step =
        tickFactors
            .map { it * unit }
            .first { it >= raw && (!integer || it % 1.0 == 0.0) }
    return Axis(step, ceil(maximum / step).toInt().coerceAtLeast(1))
}

/** Preserve the endpoints and both extremes in every bucket, in original order. */
fun sampleIndices(
    values: List<Double>,
    range: IntRange,
    limit: Int,
): List<Int> {
    require(limit >= MIN_SAMPLE_LIMIT)
    if (range.isEmpty() || range.last - range.first + 1 <= limit) return range.toList()
    val count = (limit - 2) / 2
    val size = range.last - range.first - 1
    return buildList(limit) {
        add(range.first)
        repeat(count) { bucket ->
            val start = range.first + 1 + (bucket.toLong() * size / count).toInt()
            val until = range.first + 1 + ((bucket + 1L) * size / count).toInt()
            var low = start
            var high = start
            var minimum = values[start]
            var maximum = minimum
            for (i in start + 1 until until) {
                val value = values[i]
                if (value < minimum) {
                    minimum = value
                    low = i
                } else if (value > maximum) {
                    maximum = value
                    high = i
                }
            }
            add(min(low, high))
            if (low != high) add(max(low, high))
        }
        add(range.last)
    }
}

data class PlotBounds(
    val horizontal: Viewport,
    val vertical: Axis,
    val width: Float,
    val height: Float,
)

/** Keep a real observation per occupied pixel, without joining gaps or requiring sorted input. */
inline fun <T> scatterPoints(
    samples: List<T>,
    bounds: PlotBounds,
    time: (T) -> Double,
    value: (T) -> Double,
    emit: (Float, Float) -> Unit,
) {
    val width = bounds.width
    val height = bounds.height
    val horizontal = bounds.horizontal
    val vertical = bounds.vertical
    if (width <= 0f || height <= 0f || samples.isEmpty()) return
    // Include both edges. Avoid allocating a grid for sparse data or oversized surfaces.
    val stride = width.toInt() + 1
    val cells = stride.toLong() * (height.toInt() + 1L)
    val occupied = if (samples.size > width * 2 && cells in 1L..MAX_GRID_CELLS) BitSet(cells.toInt()) else null
    for (sample in samples) {
        val t = time(sample)
        if (t !in horizontal.start..horizontal.end) continue
        val x = horizontal.x(t, width)
        val y = vertical.y(value(sample), height)
        if (y in 0f..height) {
            val pixel = y.toInt() * stride + x.toInt()
            if (occupied == null || !occupied[pixel]) {
                occupied?.set(pixel)
                emit(x, y)
            }
        }
    }
}
