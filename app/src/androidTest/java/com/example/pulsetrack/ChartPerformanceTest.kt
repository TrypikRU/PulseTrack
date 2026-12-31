package com.example.pulsetrack

import android.util.Log
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.PointMode
import androidx.compose.ui.graphics.StrokeCap
import com.example.pulsetrack.charts.Viewport
import com.example.pulsetrack.charts.axisFor
import com.example.pulsetrack.health.Pulse
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ChartPerformanceTest {
    @Test fun syntheticDayScatter() {
        val samples = List(86_400) { Pulse(it * 1000L, 70 + (it / 20) % 80) }
        val horizontal = Viewport(0.0, 86_400_000.0)
        val vertical = axisFor(149.0, integer = true)
        val canvas = Canvas(ImageBitmap(1080, 360))
        val paint =
            Paint().apply {
                strokeWidth = 9f
                strokeCap = StrokeCap.Round
            }

        fun full() =
            samples.map {
                Offset(horizontal.x(it.time.toDouble(), 1080f), vertical.y(it.bpm.toDouble(), 360f))
            }

        fun reduced() = pulsePoints(samples, horizontal, vertical, 1080f, 360f)

        fun pixels(points: List<Offset>) = points.mapTo(mutableSetOf()) { it.y.toInt() * 1081 + it.x.toInt() }
        val expected = pixels(full())
        val actual = reduced()
        assertEquals(expected, pixels(actual))
        assertEquals(expected.size, actual.size)
        assertTrue(actual.size < samples.size / 10)

        // Software rasterization isolates point drawing from frame scheduling and GPU submission.
        fun measure(prepare: () -> List<Offset>): Pair<Long, Long> {
            val start = System.nanoTime()
            val points = prepare()
            val prepared = System.nanoTime()
            canvas.drawPoints(PointMode.Points, points, paint)
            val drawn = System.nanoTime()
            return (prepared - start) to (drawn - prepared)
        }
        val baseline = mutableListOf<Pair<Long, Long>>()
        val optimized = mutableListOf<Pair<Long, Long>>()
        repeat(12) {
            if (it % 2 == 0) {
                baseline.add(measure(::full))
                optimized.add(measure(::reduced))
            } else {
                optimized.add(measure(::reduced))
                baseline.add(measure(::full))
            }
        }

        fun report(
            name: String,
            count: Int,
            runs: List<Pair<Long, Long>>,
        ) {
            val measured = runs.drop(3)
            val prepare = measured.map { it.first }.sorted()[4] / 1000
            val draw = measured.map { it.second }.sorted()[4] / 1000
            Log.i("ChartPerformance", "$name points=$count medianPrepareUs=$prepare medianSoftwareDrawUs=$draw runs=9")
        }
        report("full", samples.size, baseline)
        report("sampled", actual.size, optimized)
    }
}
