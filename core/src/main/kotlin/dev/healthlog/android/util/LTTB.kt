package dev.healthlog.android.util

import dev.healthlog.android.models.SeriesPoint
import kotlin.math.abs
import kotlin.math.floor

/** Largest Triangle Three Buckets: thins a line out and keeps its peaks. */
object LTTB {
    data class Point(val x: Double, val y: Double)

    const val seriesPlotThreshold = 500

    /** The indices to keep, ascending. The first and the last are always among them. */
    fun selectedIndices(points: List<Point>, threshold: Int): List<Int> {
        if (threshold < 3 || points.size <= threshold) return points.indices.toList()
        val sampled = mutableListOf(0)
        var a = 0
        val bucketSize = (points.size - 2).toDouble() / (threshold - 2).toDouble()
        for (i in 0 until threshold - 2) {
            val avgRangeStart = floor((i + 1) * bucketSize).toInt() + 1
            val avgRangeEnd = minOf(floor((i + 2) * bucketSize).toInt() + 1, points.size)
            val avgRangeLength = avgRangeEnd - avgRangeStart
            var avgX = 0.0
            var avgY = 0.0
            if (avgRangeLength > 0) {
                for (j in avgRangeStart until avgRangeEnd) {
                    avgX += points[j].x
                    avgY += points[j].y
                }
                avgX /= avgRangeLength.toDouble()
                avgY /= avgRangeLength.toDouble()
            } else {
                avgX = points.last().x
                avgY = points.last().y
            }
            val rangeStart = floor(i * bucketSize).toInt() + 1
            val rangeEnd = minOf(floor((i + 1) * bucketSize).toInt() + 1, points.size)
            val pointA = points[a]
            var maxArea = -1.0
            var nextA = rangeStart
            for (j in rangeStart until maxOf(rangeStart + 1, rangeEnd)) {
                if (j >= points.size) continue
                val area = abs((pointA.x - avgX) * (points[j].y - pointA.y) - (pointA.x - points[j].x) * (avgY - pointA.y)) * 0.5
                if (area > maxArea) {
                    maxArea = area
                    nextA = j
                }
            }
            sampled += nextA
            a = nextA
        }
        sampled += points.size - 1
        return sampled
    }

    fun downsampleSeries(points: List<SeriesPoint>, threshold: Int = seriesPlotThreshold): List<SeriesPoint> =
        downsample(points, threshold, x = { it.at.timeIntervalSinceReferenceDate }, y = { it.value })

    fun <Element> downsample(
        elements: List<Element>,
        threshold: Int = seriesPlotThreshold,
        x: (Element) -> Double,
        y: (Element) -> Double,
    ): List<Element> {
        if (threshold < 3 || elements.size <= threshold) return elements
        return selectedIndices(elements.map { Point(x(it), y(it)) }, threshold).map { elements[it] }
    }
}

/** Seconds since 2001, the zero of Swift's `Date`: the areas are compared in it. */
private val java.time.Instant.timeIntervalSinceReferenceDate: Double
    get() = epochSecond - 978_307_200 + nano / 1e9
