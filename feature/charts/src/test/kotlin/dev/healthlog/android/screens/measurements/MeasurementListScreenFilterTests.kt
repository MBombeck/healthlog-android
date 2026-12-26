package dev.healthlog.android.screens.measurements

import dev.healthlog.android.models.Measurement
import dev.healthlog.android.models.MeasurementSource
import dev.healthlog.android.models.MeasurementValue
import dev.healthlog.android.models.MetricKind
import dev.healthlog.android.models.ReadingOrigin
import dev.healthlog.android.models.SleepNightSplit
import dev.healthlog.android.screens.ScreensTest
import dev.healthlog.android.util.Calendar
import java.time.Instant
import java.time.OffsetDateTime
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Source, words, values and days, each alone and together. */
class MeasurementListScreenFilterTests : ScreensTest() {
    private fun row(id: String, source: MeasurementSource = MeasurementSource.manual, note: String? = null, value: Double = 80.0, at: String = "2026-11-20T09:00:00+01:00") =
        Measurement(id, MetricKind.weight, instant(at), MeasurementValue.Scalar(value), note, source)

    private fun instant(text: String): Instant = OffsetDateTime.parse(text).toInstant()
    private fun List<Measurement>.ids() = map { it.id }

    private val sources = listOf(row("a", MeasurementSource.appleHealth), row("b", MeasurementSource.withings), row("c", MeasurementSource.withings), row("d"))

    @Test
    fun `a source keeps its rows, no source and no word all of them`() {
        assertEquals(listOf("a", "b", "c", "d"), MeasurementListFilter.apply(sources, null, "").ids())
        assertEquals(listOf("b", "c"), MeasurementListFilter.apply(sources, MeasurementSource.withings, " ").ids())
        assertEquals(listOf(MeasurementSource.appleHealth, MeasurementSource.withings, MeasurementSource.manual), MeasurementListFilter.availableSources(sources))
        assertTrue(MeasurementSource.computed in MeasurementListFilter.availableSources(sources + row("sum", MeasurementSource.computed)))
    }

    @Test
    fun `words find the note, the source, the device behind it and the day`() {
        val rows = listOf(
            row("a", note = "morgens nüchtern"), row("b", note = "nach dem Sport", at = "2026-10-02T09:00:00+02:00"),
            row("c", MeasurementSource.appleHealth).copy(origin = ReadingOrigin.of(MeasurementSource.appleHealth, "com.withings.wiScaleNG|Body+", null)),
        )
        fun find(query: String, source: MeasurementSource? = null) = MeasurementListFilter.apply(rows, source, query).ids()
        assertEquals(listOf("a"), find("NÜCHTERN"))
        assertEquals(listOf("c"), find("withings"))
        assertEquals(listOf("a", "b"), find("manuell"))
        assertEquals(listOf("b"), find("oktober"))
        assertEquals(listOf("a", "c"), find("nov"))
        assertTrue(find("nüchtern", MeasurementSource.appleHealth).isEmpty())
    }

    @Test
    fun `both ends of the values count, a turned range is turned back`() {
        val rows = listOf(row("lo", value = 60.0), row("mid", value = 80.0), row("hi", value = 100.0))
        fun range(min: Double?, max: Double?) = MeasurementListFilter.applyValueRange(rows, min, max).ids()
        assertEquals(listOf("lo", "mid", "hi"), range(null, null))
        assertEquals(listOf("mid", "hi"), range(80.0, null))
        assertEquals(listOf("lo", "mid"), range(null, 80.0))
        assertEquals(listOf("mid"), range(70.0, 90.0))
        assertEquals(listOf("mid"), range(90.0, 70.0))
        val broken = listOf(row("ok"), row("nan", value = Double.NaN), row("inf", value = Double.POSITIVE_INFINITY))
        assertEquals(listOf("ok"), MeasurementListFilter.applyValueRange(broken, 70.0, null).ids())
        assertEquals(listOf("ok"), MeasurementListFilter.applyValueRange(broken, null, 1000.0).ids())
        val pressure = listOf(Measurement("bp", MetricKind.bloodPressure, Instant.EPOCH, MeasurementValue.BloodPressure(130.0, 85.0)))
        assertEquals("the upper value is meant", 1, MeasurementListFilter.applyValueRange(pressure, 120.0, 140.0).size)
        assertTrue(MeasurementListFilter.applyValueRange(pressure, 140.0, null).isEmpty())
    }

    @Test
    fun `an end that is no number says so, an empty one is open`() {
        assertTrue(ValueRangeFilterControl.isUnparseable("abc"))
        assertFalse(ValueRangeFilterControl.isUnparseable("72,4") || ValueRangeFilterControl.isUnparseable(" "))
        assertTrue(ValueRangeFilterControl.isActive("", "1"))
        assertFalse(ValueRangeFilterControl.isActive(" ", ""))
    }

    private val days = listOf(
        row("a", at = "2026-06-01T09:00:00+02:00"), row("b", at = "2026-06-15T09:00:00+02:00"), row("c", at = "2026-06-30T23:30:00+02:00"), row("d", at = "2026-07-10T09:00:00+02:00"),
    )

    @Test
    fun `days count whole at both ends, in the zone of the account`() {
        fun range(from: String?, to: String?) = MeasurementListFilter.applyDateRange(days, from?.let(::instant), to?.let(::instant), Calendar(berlin)).ids()
        assertEquals(listOf("a", "b", "c", "d"), range(null, null))
        assertEquals(listOf("b", "c", "d"), range("2026-06-15T18:00:00+02:00", null))
        assertEquals(listOf("a", "b", "c"), range(null, "2026-06-30T08:00:00+02:00"))
        assertEquals(listOf("b", "c"), range("2026-06-15T12:00:00+02:00", "2026-06-30T12:00:00+02:00"))
        assertEquals(listOf("b", "c"), range("2026-06-30T12:00:00+02:00", "2026-06-15T12:00:00+02:00"))
        clocks(account = berlin, phone = ZoneId.of("Pacific/Auckland"))
        val together = MeasurementListFilter.apply(
            days, MeasurementSource.manual, "", valueMin = 70.0, valueMax = 90.0, dateFrom = instant("2026-06-15T00:00:00+02:00"), dateTo = instant("2026-06-30T00:00:00+02:00"),
        )
        assertEquals(listOf("b", "c"), together.ids())
    }

    @Test
    fun `a sleep day with naps names its parts, one without says nothing more`() {
        assertEquals("Nacht 7 Std. 10 Min., Nickerchen 40 Min.", SleepNightSplit(430.0, 1, 40.0).breakdownLine)
        assertEquals("Nur Nickerchen", SleepNightSplit(null, 1, 40.0).breakdownLine)
        assertEquals(null, SleepNightSplit(430.0, 0, 0.0).breakdownLine)
    }

    @Test
    fun `source, split, the clock of the place and the note are one line`() {
        assertEquals("Manuell, nach dem Sport", MeasurementRow.detailLine(row("a", note = "nach dem Sport")))
        assertEquals("Manuell", MeasurementRow.detailLine(row("a", note = "  ")))
        val night = row("s", MeasurementSource.appleHealth, note = "spät").copy(kind = MetricKind.sleep, sleepSplit = SleepNightSplit(430.0, 1, 40.0))
        assertEquals("Apple Health, ${night.sleepSplit?.breakdownLine}, spät", MeasurementRow.detailLine(night))
        val away = row("t").copy(timeZone = "America/New_York")
        val line = MeasurementRow.detailLine(away).orEmpty()
        assertTrue(line, "New York" in line && "03:00" in line)
        assertEquals("Manuell", MeasurementRow.detailLine(row("t").copy(timeZone = "Europe/Berlin")))
    }
}
