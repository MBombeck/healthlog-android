package dev.healthlog.android.screens.timeline

import dev.healthlog.android.models.TimelineBucket
import dev.healthlog.android.models.TimelineDay
import dev.healthlog.android.models.TimelineItem
import dev.healthlog.android.models.TimelineItemKind
import dev.healthlog.android.models.TimelineLane
import dev.healthlog.android.models.TimelineLaneKey
import dev.healthlog.android.models.TimelineRange
import dev.healthlog.android.models.TimelineRead
import dev.healthlog.android.models.TimelineValuePoint
import dev.healthlog.android.models.TimelineValueSeries
import dev.healthlog.android.models.TimelineZoom
import dev.healthlog.android.screens.RuleTest
import dev.healthlog.android.models.UnitPreferences
import kotlin.math.pow
import org.junit.Assert.assertTrue
import org.junit.Test

/** From `TimelineZoomPerformanceTests.swift`. The bound catches a frame that reads every date again, it does not time one. */
class TimelineZoomPerformanceTests : RuleTest() {
    private val today = checkNotNull(TimelineDay.number("2026-11-17"))
    private val first = today - 1094

    /** Lines with a value on every day of three years, and a year of doses. */
    private fun read(lines: Int): TimelineRead {
        val keys = listOf("WEIGHT", "BLOOD_PRESSURE_SYS", "BLOOD_PRESSURE_DIA", "RESTING_HEART_RATE", "SLEEP_DURATION", "PULSE", "ACTIVITY_STEPS", "BODY_FAT")
        val doses = (0 until 12).map {
            TimelineItem(id = "d$it", kind = if (it == 0) TimelineItemKind.medication else TimelineItemKind.doseChange, start = TimelineDay.key(today - 360 + it * 30), open = it == 0, label = "Ramipril", sub = "5 mg", group = "d0")
        }
        return TimelineRead(
            zoom = TimelineZoom.range,
            range = TimelineRange(from = TimelineDay.key(first), to = TimelineDay.key(today), dataFrom = TimelineDay.key(first)),
            lanes = listOf(TimelineLane(TimelineLaneKey.medications, doses)),
            bucket = TimelineBucket.day,
            series = keys.take(lines).mapIndexed { index, key ->
                TimelineValueSeries(key, null, (first..today).map { TimelineValuePoint(TimelineDay.key(it), 70.0 + it * (index + 3) % 17, 3) })
            },
        )
    }

    /** From three years down to a week. */
    private fun millisecondsPerFrame(read: TimelineRead, frames: Int = 120): Double {
        val wording = TimelineWording(read, UnitPreferences.standard)
        var window = TimelineWindow(from = first, to = today + 30)
        val step = (7.0 / 1125.0).pow(1.0 / frames)
        var rows = 0
        val started = System.nanoTime()
        repeat(frames) {
            window = window.zoomed(by = 1 / step, anchor = 0.9, maximumDays = 1200, latestEnd = today + 30)
            val content = TimelineBoardContent.make(read, window, today, chosenValues = read.series.map { it.key }, hiddenLanes = emptySet(), wording = wording)
            rows += content.values.size + content.lanes.size
        }
        assertTrue("$rows rows, ${window.span} days", rows > 0 && window.span < 30)
        return (System.nanoTime() - started) / 1e6 / frames
    }

    @Test
    fun `a frame of a zoom builds only what stands in the window`() {
        val (usual, heavy) = millisecondsPerFrame(read(lines = 3)) to millisecondsPerFrame(read(lines = 8))
        println("timeline-zoom-frame usual: %.3f ms, heavy: %.3f ms".format(usual, heavy))
        assertTrue("$usual ms", usual < 40)
        assertTrue("$heavy ms", heavy < 80)
    }
}
