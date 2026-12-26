package dev.healthlog.android.screens.labs

import dev.healthlog.android.designsystem.HLTimeRange
import dev.healthlog.android.models.RecordedNumber
import dev.healthlog.android.models.labs.BiomarkerDTO
import dev.healthlog.android.models.labs.LabRangeStatus
import dev.healthlog.android.models.labs.LabResultDTO
import dev.healthlog.android.screens.ScreensTest
import java.time.Instant
import java.time.temporal.ChronoUnit
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

internal fun labRow(
    id: String, value: Double?, takenAt: String = "2026-10-21T08:00:00Z", analyte: String = "INR", biomarkerId: String? = null, low: Double? = null, high: Double? = null,
    status: LabRangeStatus = LabRangeStatus.inRange, text: String? = null, unit: String = "", printed: Double? = null,
) = LabResultDTO(
    id = id, biomarkerId = biomarkerId, panel = null, analyte = analyte, value = value, valueText = text, unit = unit, referenceLow = low, referenceHigh = high, takenAt = takenAt,
    source = "MANUAL", hasNote = false, rangeStatus = status, createdAt = takenAt, updatedAt = takenAt, sourceValue = printed,
)

internal fun labMarker(id: String, name: String, unit: String = "", low: Double? = null, high: Double? = null, aliases: List<String> = emptyList()) = BiomarkerDTO(
    id = id, name = name, unit = unit, lowerBound = low, upperBound = high, panel = null, hasContext = false, context = null, createdAt = "", updatedAt = "", aliases = aliases,
)

/** What the page of a marker works out: its readings, the period it opens on, its figures and the place on the range. */
class BiomarkerSeriesTests : ScreensTest() {
    private val now = Instant.parse("2026-06-22T12:00:00Z")

    private fun ago(days: Int) = now.minus(days.toLong(), ChronoUnit.DAYS).toString()
    private fun reading(days: Int, value: Double? = 1.2) = labRow("r$days", value, ago(days), text = if (value == null) "positiv" else null)
    private fun figures(vararg values: Double?) = values.mapIndexed { index, value -> labRow("v$index", value, ago(index)) }

    // MARK: - Readings

    @Test
    fun `the readings of one name, whatever its case, newest first, and none for no name`() {
        val labs = listOf(labRow("a", 30.0, ago(3), "GGT"), labRow("b", 20.0, ago(2), "ALT"), labRow("c", 40.0, ago(1), "ggt"), labRow("d", 1.0, ago(0), ""))
        assertEquals(listOf("c", "a"), BiomarkerSeries.rows(forAnalyte = "GGT", `in` = labs).map { it.id })
        assertTrue(BiomarkerSeries.rows(forAnalyte = "", `in` = labs).isEmpty())
    }

    @Test
    fun `the readings that are linked to a marker`() {
        val labs = listOf(labRow("a", 30.0, biomarkerId = "bm-1"), labRow("b", 35.0, biomarkerId = "bm-2"))
        assertEquals(listOf("a"), BiomarkerSeries.linkedRows(forBiomarkerId = "bm-1", `in` = labs).map { it.id })
    }

    @Test
    fun `a period keeps what lies in it, and all keeps all`() {
        val labs = listOf(0, 5, 20, 200).map { reading(it) }
        fun ids(range: HLTimeRange) = BiomarkerSeries.windowed(labs, range, now).map { it.id }
        assertEquals(listOf("r0", "r5"), ids(HLTimeRange.week))
        assertEquals(listOf("r0", "r5", "r20"), ids(HLTimeRange.month))
        assertEquals(4, ids(HLTimeRange.all).size)
        assertEquals("a time nobody can read is not dropped", 1, BiomarkerSeries.windowed(listOf(labRow("x", 1.0, "no time")), HLTimeRange.week, now).size)
    }

    @Test
    fun `the page opens on the smallest period with two values to draw, never below the usual one`() {
        fun opening(vararg rows: LabResultDTO) = BiomarkerSeries.openingRange(rows.toList(), now)
        assertEquals(HLTimeRange.standard, opening(reading(3), reading(20)))
        assertEquals(HLTimeRange.standard, opening(reading(0), reading(1), reading(2)))
        assertEquals(HLTimeRange.sixMonths, opening(reading(27), reading(60)))
        assertEquals(HLTimeRange.year, opening(reading(27), reading(300)))
        assertEquals("a result in words is nothing to draw", HLTimeRange.sixMonths, opening(reading(2), reading(5, null), reading(90)))
        for (rows in listOf(arrayOf(reading(27), reading(500)), arrayOf(reading(2)), arrayOf())) assertEquals(HLTimeRange.all, opening(*rows))
    }

    // MARK: - Figures

    @Test
    fun `mean, least, most and median leave a reading without a number out`() {
        val rows = figures(10.0, null, 20.0, 30.0)
        val stats = BiomarkerSeries.stats(rows)!!
        assertEquals(listOf(10.0, 30.0, 20.0), listOf(stats.min, stats.max, stats.mean))
        assertEquals(3, stats.count)
        assertEquals(20.0, BiomarkerSeries.median(rows)!!, 0.0)
        assertEquals(25.0, BiomarkerSeries.median(figures(10.0, 50.0, 20.0, 30.0))!!, 0.0)
        assertNull(BiomarkerSeries.stats(emptyList()))
        assertNull(BiomarkerSeries.median(emptyList()))
        assertEquals("a real zero stays", listOf("v0", "v2"), BiomarkerSeries.valueBearing(figures(5.0, null, 0.0)).map { it.id })
        assertNull("one value has no statistic", BiomarkerSeries.pageStats(figures(5.0)))
    }

    @Test
    fun `the figures of a suppressed TSH are not zero`() {
        Locale.setDefault(Locale.US)
        val rows = figures(0.004, 0.01, 0.02)
        val cells = BiomarkerSeries.statCells(BiomarkerSeries.stats(rows)!!, BiomarkerSeries.median(rows), "mIU/L", rows)
        assertEquals(listOf("0.004", "0.0113", "0.02", "0.01"), cells.map { it.value })
    }

    @Test
    fun `least and most of converted readings have the precision of the report`() {
        Locale.setDefault(Locale.US)
        val rows = listOf(labRow("a", 5.172_097, printed = 200.0), labRow("b", 6.206_517, printed = 240.0))
        val cells = BiomarkerSeries.statCells(BiomarkerSeries.stats(rows)!!, median = null, "mmol/L", rows)
        assertEquals(listOf("5.17", "6.21"), listOf(cells.first().value, cells.last().value))
    }

    @Test
    fun `a statistic keeps its usual decimals and gains digits only when it is small`() {
        fun en(value: Double) = RecordedNumber.statisticText(value, fractionDigits = 1, locale = Locale.US)
        assertEquals(listOf("54.3", "123.5", "2", "0", "0.0113", "-0.0065"), listOf(54.333, 123.46, 2.0, 0.0, 0.034 / 3, -0.0065).map(::en))
    }

    @Test
    fun `only what the server judged counts for the share in range`() {
        val rows = listOf(LabRangeStatus.inRange, LabRangeStatus.above, LabRangeStatus.unknown).mapIndexed { index, status -> labRow("s$index", 1.0, status = status) }
        assertEquals(BiomarkerSeries.InRangeShare(1, 2), BiomarkerSeries.inRangeShare(rows))
        assertNull(BiomarkerSeries.inRangeShare(rows.drop(2)))
    }

    // MARK: - The page

    @Test
    fun `the history is read again when the unit changes`() {
        fun key(unit: String) = BiomarkerDetailScreen.historyKey(labMarker("bm", "Visus", unit), "Visus")
        assertNotEquals(key("1"), key("dpt"))
        assertEquals("Visus", BiomarkerDetailScreen.historyKey(null, "Visus"))
    }

    @Test
    fun `the card has the five newest`() {
        assertEquals(listOf("v0", "v1", "v2", "v3", "v4"), BiomarkerLatestValuesSection.latest(figures(1.0, 2.0, 3.0, 4.0, 5.0, 6.0)).map { it.id })
        assertEquals(2, BiomarkerLatestValuesSection.latest(figures(1.0, 2.0)).size)
    }
}
