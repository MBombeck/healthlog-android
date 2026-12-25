package dev.healthlog.android.screens.timeline

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.unit.dp
import dev.healthlog.android.models.TimelineBucket
import dev.healthlog.android.models.TimelineDay
import dev.healthlog.android.models.TimelineItem
import dev.healthlog.android.models.TimelineItemKind
import dev.healthlog.android.models.TimelineLabBand
import dev.healthlog.android.models.TimelineLabPoint
import dev.healthlog.android.models.TimelineLabSeries
import dev.healthlog.android.models.TimelineLane
import dev.healthlog.android.models.TimelineLaneKey
import dev.healthlog.android.models.TimelineRange
import dev.healthlog.android.models.TimelineRead
import dev.healthlog.android.models.TimelineValuePoint
import dev.healthlog.android.models.TimelineValueSeries
import dev.healthlog.android.models.TimelineZoom
import dev.healthlog.android.models.labs.LabRangeStatus
import dev.healthlog.android.screens.RuleTest
import dev.healthlog.android.util.localized
import kotlin.math.abs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** What the board draws from an answer: days, lines, lanes, the card below, and the window over them. */
class TimelineTracksTests : RuleTest() {
    companion object {
        fun day(key: String): Int = checkNotNull(TimelineDay.number(key)) { key }
        val quarter = TimelineWindow(from = day("2026-09-01"), to = day("2026-11-30"))
        fun weekly(vararg starts: String) = starts.mapIndexed { index, start -> TimelineValuePoint(t = start, mean = 80.0 + index, count = 4) }
        fun weight(points: List<TimelineValuePoint>) = TimelineValueTrack.meanTrack("WEIGHT", TimelineValueSource.measurement, "kg", points, TimelineBucket.week, quarter)
        private val today = day("2026-11-17")

        private fun item(id: String, kind: TimelineItemKind, start: String, end: String? = null, open: Boolean = false, label: String = "Mounjaro", sub: String? = null, group: String? = null) =
            TimelineItem(id = id, kind = kind, start = start, end = end, open = open, label = label, sub = sub, group = group)

        private val mounjaro = listOf(
            item("m1", TimelineItemKind.medication, "2026-02-20", open = true, sub = "2.5 mg", group = "m1"),
            item("d1", TimelineItemKind.doseChange, "2026-02-20", sub = "2.5 mg", group = "m1"),
            item("d2", TimelineItemKind.doseChange, "2026-03-24", sub = "5 mg", group = "m1"),
            item("d3", TimelineItemKind.doseChange, "2026-10-01", sub = "7.5 mg", group = "m1"),
            item("p1", TimelineItemKind.pause, "2026-10-10", end = "2026-10-16", group = "m1"),
        )
    }

    // MARK: - Days

    @Test
    fun `the keys of the days round-trip, and what is no day is null`() {
        assertEquals(0, TimelineDay.number("1970-01-01"))
        for (key in listOf("2024-02-29", "1999-12-31", "2000-03-01", "2026-11-17", "2100-02-28")) assertEquals(key, TimelineDay.key(day(key)))
        for (key in listOf("2025-02-29", "2026-13-01", "26-1-1")) assertNull(key, TimelineDay.number(key))
        assertEquals(0 to 6, TimelineDay.weekday(day("2026-11-16")) to TimelineDay.weekday(day("2026-11-22")))
    }

    @Test
    fun `the stretches begin like those of the server`() {
        val day = day("2026-11-19")
        assertEquals("2026-11-16", TimelineDay.key(TimelineDay.bucketStart(day, TimelineBucket.week)))
        assertEquals("2026-11-01", TimelineDay.key(TimelineDay.bucketStart(day, TimelineBucket.month)))
        assertEquals("2026-10-01", TimelineDay.key(TimelineDay.bucketStart(day, TimelineBucket.quarter)))
        assertEquals("2026-12-01", TimelineDay.key(TimelineDay.bucketAfter(day("2026-11-01"), TimelineBucket.month)))
        assertEquals("2027-01-01", TimelineDay.key(TimelineDay.bucketAfter(day("2026-10-01"), TimelineBucket.quarter)))
        fun apart(other: String, bucket: TimelineBucket) = TimelineDay.bucketIndex(day(other), bucket) - TimelineDay.bucketIndex(day, bucket)
        assertEquals(listOf(1, 2, 1), listOf(apart("2026-11-23", TimelineBucket.week), apart("2027-01-05", TimelineBucket.month), apart("2027-01-05", TimelineBucket.quarter)))
    }

    // MARK: - Lines

    @Test
    fun `neighbouring weeks are one run, two missing weeks a dashed bridge, five a break`() {
        val track = weight(weekly("2026-09-07", "2026-09-14", "2026-10-05", "2026-10-12", "2026-11-23"))
        assertEquals(5, track.points.size)
        assertEquals(listOf(listOf("2026-09-07", "2026-09-14"), listOf("2026-10-05", "2026-10-12")), track.runs.map { run -> run.map { it.id } })
        assertEquals(listOf(listOf("2026-09-14", "2026-10-05")), track.bridges.map { bridge -> bridge.map { it.id } })
        assertEquals("2026-11-23", track.latest?.id)
        assertEquals(day("2026-09-07") + 3.5, track.points[0].day, 0.0)
    }

    @Test
    fun `a mean of fewer than three readings is thin, and the last step is the trend`() {
        val points = listOf(TimelineValuePoint("2026-11-02", 90.0, 2), TimelineValuePoint("2026-11-09", 88.0, 5))
        val track = weight(points)
        assertEquals(listOf(true, false), track.points.map { it.isThin })
        assertEquals(TimelineTrend.falling, track.trend)
        assertTrue(88.0 in track.domain && 90.0 in track.domain)
        val single = weight(points.drop(1))
        assertTrue(single.trend == TimelineTrend.unknown && single.runs.isEmpty())
        val outside = weight(weekly("2026-05-04", "2027-01-04"))
        assertTrue(outside.isEmpty && outside.trend == TimelineTrend.unknown)
    }

    private val ggt = TimelineLabSeries(
        key = "lab:ggt", biomarkerId = "ggt", name = "GGT", panel = null, unit = "U/L", band = TimelineLabBand(low = null, high = 60.0),
        points = listOf(
            TimelineLabPoint(id = "a", date = "2026-09-10", value = 41.0, rangeStatus = LabRangeStatus.inRange),
            TimelineLabPoint(id = "b", date = "2026-11-05", value = 72.0, rangeStatus = LabRangeStatus.above),
            TimelineLabPoint(id = "c", date = "2025-01-01", value = 90.0, rangeStatus = LabRangeStatus.above),
        ),
        excluded = 0,
    )

    @Test
    fun `a symptom has the scale from 0 to 10, a lab line its range and marks for what is outside`() {
        val symptom = TimelineValueTrack.meanTrack("symptom:x", TimelineValueSource.symptom, null, listOf(TimelineValuePoint("2026-10-05", 3.0, 1)), TimelineBucket.week, quarter)
        assertEquals(0.0..10.0, symptom.domain)
        val track = TimelineValueTrack.labTrack(ggt, quarter)
        assertEquals(listOf("a" to false, "b" to true), track.points.map { it.id to it.isOutOfRange })
        assertTrue(listOf(41.0, 60.0, 72.0).all { it in track.domain })
        assertEquals(ggt.band, track.band)
        assertEquals(1 to TimelineTrend.rising, track.runs.size to track.trend)
    }

    // MARK: - Lanes

    @Test
    fun `one medication, one row, cut at every change of the dose, with a pause as a gap`() {
        val row = TimelineLaneTrack.medicationRows(mounjaro, quarter, today).single()
        assertEquals("Mounjaro", row.title)
        val bars = row.bars.filter { !it.isPause }
        assertEquals(listOf("Mounjaro 5 mg", "7.5 mg"), bars.map { it.label })
        assertEquals(listOf(day("2026-03-24"), day("2026-10-01")), bars.map { it.start })
        assertEquals(day("2026-10-01"), bars[0].endExclusive)
        assertTrue(bars[1].open && bars[1].endExclusive == today + 1 && bars[1].beginsWithChange)
        val pause = row.bars.single { it.isPause }
        assertEquals(day("2026-10-10") to day("2026-10-17"), pause.start to pause.endExclusive)
        val wide = TimelineLaneTrack.medicationRows(mounjaro, TimelineWindow(day("2026-01-01"), day("2026-11-30")), today).single()
        assertEquals("Mounjaro 2.5 mg", wide.bars.first().label)
    }

    @Test
    fun `the dose on a day, unknown before the first change`() {
        val group = TimelineMedicationGroup.groups(mounjaro).single()
        assertEquals(listOf(null, "5 mg", "7.5 mg"), listOf("2026-01-01", "2026-03-24", "2026-11-17").map { group.dose(on = it) })
        assertEquals(listOf("2.5 mg", "5 mg", "7.5 mg"), group.segments(of = group.periods[0]).map { it.dose })
    }

    @Test
    fun `courses are the stretches, and a single intake is a mark`() {
        val items = listOf(
            item("o1", TimelineItemKind.medication, "2026-06-01", open = true, label = "Omega 3", sub = "2 mg", group = "o1"),
            item("c1", TimelineItemKind.course, "2026-06-01", end = "2026-09-20", label = "Omega 3", group = "o1"),
            item("i1", TimelineItemKind.medication, "2026-10-03", end = "2026-10-03", label = "Ibuprofen", sub = "400 mg", group = "i1"),
        )
        val (omega, ibuprofen) = TimelineLaneTrack.medicationRows(items, quarter, today)
        assertEquals(listOf("Omega 3", "Ibuprofen"), listOf(omega.title, ibuprofen.title))
        assertEquals(listOf(day("2026-06-01"), day("2026-09-21")), omega.bars.map { it.start })
        assertTrue(omega.marks.isEmpty() && ibuprofen.bars.isEmpty())
        assertEquals(listOf("Ibuprofen 400 mg"), ibuprofen.marks.map { it.label })
    }

    private val cold = item("e1", TimelineItemKind.episode, "2026-09-30", end = "2026-10-03", label = "Infection")

    @Test
    fun `spans that overlap stack, and points stand on a row above them`() {
        val items = listOf(
            item("e1", TimelineItemKind.episode, "2026-09-05", end = "2026-09-20", label = "Cold"),
            item("e2", TimelineItemKind.episode, "2026-09-15", end = "2026-09-25", label = "Bronchitis"),
            item("e3", TimelineItemKind.episode, "2026-10-01", end = "2026-10-08", label = "Infection"),
            item("v1", TimelineItemKind.visit, "2026-09-16", label = "Check-up"),
            item("old", TimelineItemKind.episode, "2025-01-01", end = "2025-01-05", label = "Old"),
        )
        val rows = TimelineLaneTrack.packedRows(items, TimelineLaneKey.illness, quarter, today) { it.label }
        assertEquals(listOf("Check-up"), rows[0].marks.map { it.label })
        assertEquals(listOf(listOf("Cold", "Infection"), listOf("Bronchitis")), rows.drop(1).map { row -> row.bars.map { it.label } })
    }

    private fun read(vararg lanes: TimelineLane, series: List<TimelineValueSeries> = emptyList(), labs: List<TimelineLabSeries> = emptyList()) = TimelineRead(
        zoom = TimelineZoom.quarter, range = TimelineRange(from = "2026-08-19", to = "2026-11-17", dataFrom = "2023-01-01"),
        lanes = lanes.toList(), bucket = TimelineBucket.week, series = series, labSeries = labs,
    )

    @Test
    fun `the lanes stand in the order of the server, and a hidden or empty one is no row`() {
        val read = read(
            TimelineLane(TimelineLaneKey.medications, mounjaro), TimelineLane(TimelineLaneKey.illness, listOf(cold)),
            TimelineLane(TimelineLaneKey.visits, listOf(item("v", TimelineItemKind.visit, "2025-01-01"))),
        )
        fun keys(hidden: Set<TimelineLaneKey>) = TimelineLaneTrack.tracks(read, quarter, today, hidden) { it.label }.map { it.key }
        assertEquals(listOf(TimelineLaneKey.illness, TimelineLaneKey.medications), keys(emptySet()))
        assertEquals(listOf(TimelineLaneKey.medications), keys(setOf(TimelineLaneKey.illness)))
    }

    @Test
    fun `the card of a week names what touches it, a medication once with its new dose, the means and the readings`() {
        val read = read(
            TimelineLane(TimelineLaneKey.medications, mounjaro),
            TimelineLane(TimelineLaneKey.illness, listOf(cold, item("c1", TimelineItemKind.chronic, "2023-01-01", open = true, label = "High blood pressure"))),
            series = listOf(TimelineValueSeries("WEIGHT", "kg", listOf(TimelineValuePoint("2026-09-28", 89.2, 3)))),
            labs = listOf(ggt.copy(points = listOf(TimelineLabPoint(id = "r", date = "2026-10-02", value = 72.0, rangeStatus = LabRangeStatus.above)))),
        )
        fun summary(key: String, hidden: Set<TimelineLaneKey> = emptySet()) = TimelineSummary.make(read, day(key), today, hidden)
        val week = summary("2026-10-01")
        assertEquals("2026-09-28" to "2026-10-04", TimelineDay.key(week.from) to TimelineDay.key(week.to))
        assertEquals(listOf("Infection", "Mounjaro"), week.entries.map { it.item.label })
        assertEquals("7.5 mg", week.entries.last().item.sub)
        assertEquals(listOf(TimelineSummary.Value("WEIGHT", 89.2, 3)), week.values)
        assertEquals(listOf("r"), week.readings.map { it.point.id })
        assertEquals(listOf(TimelineItemKind.pause), summary("2026-10-12").entries.map { it.item.kind })
        assertEquals(listOf("Infection"), summary("2026-10-01", setOf(TimelineLaneKey.medications)).entries.map { it.item.label })
        assertEquals(day("2026-10-16"), TimelineSummary.latestDataDay(read, quarter, today))
    }

    // MARK: - The window

    @Test
    fun `a period spans its days up to today with a little room after, and everything begins at the record`() {
        val quarter = TimelinePeriod.quarter.window(today, dataFrom = null)
        assertEquals(91 to today + 7, quarter.span to quarter.to)
        val week = TimelinePeriod.week.window(today, dataFrom = null)
        assertEquals(7 to today + 1, week.span to week.to)
        val all = TimelinePeriod.all.window(today, dataFrom = day("2023-11-18"))
        assertTrue(all.from == day("2023-11-18") && all.to > today)
        assertFalse(TimelinePeriod.custom in TimelinePeriod.allCases)
    }

    @Test
    fun `a window asks for its days up to today, everything asks for all`() {
        val half = TimelinePeriod.request(TimelinePeriod.halfYear.window(today, null), TimelinePeriod.halfYear, today)
        assertEquals(TimelinePeriod.Request(TimelineZoom.range, from = "2026-06-04", to = "2026-11-17"), half)
        assertEquals(TimelinePeriod.Request(TimelineZoom.all), TimelinePeriod.request(quarter, TimelinePeriod.all, today))
        val future = TimelinePeriod.request(TimelineWindow(today + 3, today + 9), TimelinePeriod.custom, today)
        assertEquals("2026-11-17" to "2026-11-17", future.from to future.to)
    }

    @Test
    fun `a zoom holds the day under the fingers and keeps its bounds`() {
        val quarter = TimelinePeriod.quarter.window(today, null)
        val closer = quarter.zoomed(by = 2.0, anchor = 0.5, maximumDays = 1000, latestEnd = today + 7)
        assertTrue(abs(closer.span - 46) <= 1)
        assertTrue(abs((quarter.from + quarter.span / 2.0) - (closer.from + closer.span / 2.0)) <= 1)
        val tight = quarter.zoomed(by = 100.0, anchor = 1.0, maximumDays = 1000, latestEnd = today + 7)
        assertTrue(tight.span == TimelineWindow.minimumSpan && tight.to <= today + 7)
        val wide = quarter.zoomed(by = 0.01, anchor = 0.5, maximumDays = 400, latestEnd = today + 7)
        assertTrue(wide.span == 400 && wide.to <= today + 7)
        val moved = quarter.panned(by = -30, latestEnd = today + 7)
        assertEquals(quarter.from - 30 to quarter.span, moved.from to moved.span)
        assertEquals(today + 7, quarter.panned(by = 30, latestEnd = today + 7).to)
        assertEquals(-23, TimelineSelectionLayer.days(forSwipe = 100.0, width = 400.0, span = 92))
    }

    @Test
    fun `the axis steps from days to years, and its marks begin on their step`() {
        val expected = mapOf(
            7 to TimelineAxisStep.day, 30 to TimelineAxisStep.week, 91 to TimelineAxisStep.month, 182 to TimelineAxisStep.month,
            365 to TimelineAxisStep.quarter, 1100 to TimelineAxisStep.year, 3650 to TimelineAxisStep.year,
        )
        for ((span, step) in expected) {
            val window = TimelineWindow(from = day("2026-11-24") - span + 1, to = day("2026-11-24"))
            assertEquals("$span", step, TimelineAxisStep.step(window, width = 420.0))
            val starts = step.starts(window)
            assertTrue(starts.all { window.contains(it) })
            when (step) {
                TimelineAxisStep.day -> assertEquals(7, starts.size)
                TimelineAxisStep.week -> assertTrue(starts.all { TimelineDay.weekday(it) == 0 })
                TimelineAxisStep.month, TimelineAxisStep.quarter -> assertTrue(starts.all { TimelineDay.components(it).day == 1 })
                TimelineAxisStep.year -> assertTrue(starts.all { TimelineDay.components(it).let { d -> d.month == 1 && d.day == 1 } })
            }
        }
    }

    @Test
    fun `a young record begins at its first entry, at least four weeks back`() {
        fun from(first: String) = TimelinePeriod.youngRecordWindow(quarter, day(first), today).from
        assertEquals(day("2026-10-10"), from("2026-10-10"))
        assertEquals(today - 27, from("2026-11-12"))
        assertEquals(quarter.from, from("2024-01-01"))
    }

    @Test
    fun `narrow windows set the names above the tracks, from 600 on the board`() {
        for (width in listOf(320.0, 440.0, 466.0, 540.0, 669.0, 744.0, 834.0, 1032.0, 1376.0)) {
            val style = TimelineLayoutStyle.style(width)
            assertEquals(if (width >= 600) TimelineLayoutStyle.board else TimelineLayoutStyle.stacked, style)
            val column = TimelineLayoutStyle.labelColumnWidth(width)
            if (style == TimelineLayoutStyle.board) assertTrue(column in 180.0..240.0 && width - column >= 380)
        }
    }

    @Test
    fun `the value of a line in the chosen stretch, and its range in words`() {
        val track = weight(weekly("2026-10-05", "2026-10-12"))
        assertEquals(81.0, TimelineValueLabel.value(track, day("2026-10-14"), TimelineBucket.week))
        assertNull(TimelineValueLabel.value(track, day("2026-10-20"), TimelineBucket.week))
        assertEquals(localized("timeline.labs.rangeUpTo %@", "60"), TimelineAccessibility.range(TimelineLabBand(low = null, high = 60.0)))
        assertNotNull(TimelineAccessibility.range(TimelineLabBand(low = 4.0, high = 5.6)))
        assertNull(TimelineAccessibility.range(null))
    }

    @Test
    fun `a swipe moves the axis only when it runs sideways`() {
        assertTrue(TimelineSelectionLayer.isSideways(Offset(300f, 40f)))
        assertFalse(TimelineSelectionLayer.isSideways(Offset(120f, 200f)))
        assertFalse(TimelineSelectionLayer.isSideways(Offset.Zero))
    }

    @Test
    fun `a place on the axis is a day inside the window, and the band covers its stretch`() {
        assertEquals(listOf(quarter.from, quarter.to, quarter.from), listOf(0.0, 1.0, -2.0).map { quarter.day(atFraction = it) })
        assertEquals(0.0, quarter.fraction(quarter.from.toDouble()), 0.0)
        val (start, width) = TimelineSelectionLayer.bandRange(day("2026-11-18"), TimelineBucket.week, quarter, 910.dp)
        assertEquals(70f, width.value, 0.01f)
        assertEquals(760f, start.value, 0.01f)
    }

    // MARK: - From `TimelineDensityTests`

    @Test
    fun `a chosen day shows its stretch, else the last point before it`() {
        val track = weight(weekly("2026-10-05", "2026-10-12"))
        val inside = TimelineValueLabel.reading(track, day("2026-10-14"), TimelineBucket.week)
        assertEquals(true to 81.0, inside?.isInBucket to inside?.value)
        val later = TimelineValueLabel.reading(track, day("2026-10-28"), TimelineBucket.week)
        assertEquals(false to 81.0, later?.isInBucket to later?.value)
        assertNull(TimelineValueLabel.reading(track, day("2026-09-20"), TimelineBucket.week))
    }
}
