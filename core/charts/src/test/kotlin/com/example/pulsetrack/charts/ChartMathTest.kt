package com.example.pulsetrack.charts

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ChartMathTest {
    @Test fun scatterKeepsRealPointsOnEdgesAndGapsWithoutSorting() {
        val samples =
            listOf(
                10.0 to 10.0,
                0.0 to 0.0,
                0.2 to 0.0,
                0.0 to 9.0,
                -1.0 to 5.0,
                11.0 to 7.0,
            ) + List(30) { 0.0 to 0.0 }
        val points = mutableListOf<Pair<Float, Float>>()
        scatterPoints(
            samples,
            PlotBounds(
                Viewport(0.0, 10.0),
                Axis(5.0, 2),
                10f,
                10f,
            ),
            { it.first },
            { it.second },
        ) { x, y -> points.add(x to y) }
        assertEquals(listOf(10f to 0f, 0f to 10f, 0f to 1f), points)
    }

    @Test fun sparsePointsRetainSubpixelPrecisionAndEmptyPlotsEmitNothing() {
        fun plot(
            values: List<Double>,
            width: Float,
        ) = buildList {
            scatterPoints(
                values,
                PlotBounds(
                    Viewport(0.0, 10.0),
                    Axis(10.0, 1),
                    width,
                    10f,
                ),
                { it },
                { it },
            ) { x, _ -> add(x) }
        }
        assertEquals(listOf(1.2f, 1.3f), plot(listOf(1.2, 1.3), 10f))
        assertTrue(plot(emptyList(), 10f).isEmpty())
        assertTrue(plot(listOf(1.0), 0f).isEmpty())
    }

    @Test fun denseSamplingReadsEachInteriorPointOnceAndKeepsFirstTies() {
        var reads = 0
        val data =
            object : AbstractList<Double>() {
                override val size = 100_000

                override fun get(index: Int): Double {
                    reads++
                    return if (index % 2 == 0) 10.0 else 0.0
                }
            }
        assertEquals(listOf(10, 11, 12, 99_999), sampleIndices(data, 10..99_999, 4))
        assertEquals(99_988, reads)
    }

    @Test fun coordinateRoundTripAndClipping() {
        val view = Viewport(3.0, 13.0)
        assertEquals(7.5, view.index(view.x(7.5, 200f), 200f), 0.00001)
        assertEquals(3, view.nearest(-1f, 200f))
        assertEquals(13, view.nearest(300f, 200f))
        assertEquals(8, view.nearest(103f, 200f))
    }

    @Test fun zoomKeepsAnchorAndPanStaysInsideData() {
        val original = Viewport(0.0, 30.0)
        val scaled = original.transform(50f, 0f, 3f, 100f, 30)
        assertEquals(15.0, scaled.index(50f, 100f), 0.001)
        assertEquals(0.0, scaled.transform(50f, 999f, 1f, 100f, 30).start, 0.001)
        assertEquals(30.0, scaled.transform(50f, -999f, 1f, 100f, 30).end, 0.001)
        assertEquals(original, scaled.transform(50f, 0f, 0.1f, 100f, 30))
    }

    @Test fun axisIncludesMaximumAndWorksForEmptyWeeks() {
        assertEquals(80f, axisFor(0.0).y(0.0, 80f), 0.01f)
        assertEquals("1", axisFor(1.0, true).label(1))
        assertEquals("2,5к", axisFor(9800.0).label(1))
        assertTrue(axisFor(30.01).top >= 30.01)
    }

    @Test fun denseSeriesPreservesPeaksAndOrder() {
        val data = MutableList(10000) { 1.0 }
        data[258] = 900.0
        data[260] = 0.0
        val sample = sampleIndices(data, data.indices, 120)
        assertTrue(sample.size <= 120)
        assertTrue(sample.containsAll(listOf(0, 258, 260, 9999)))
        assertEquals(sample.distinct().sorted(), sample)
        assertEquals(listOf(4, 5), sampleIndices(data, 4..5, 8))
    }
}
