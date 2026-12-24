package dev.healthlog.android.models

import dev.healthlog.android.models.custommetrics.CustomMetricBandStatus
import dev.healthlog.android.models.custommetrics.CustomMetricDTO
import dev.healthlog.android.models.custommetrics.CustomMetricEntryDTO
import dev.healthlog.android.models.custommetrics.CustomMetricFormat
import dev.healthlog.android.models.custommetrics.CustomMetricLatestDTO
import dev.healthlog.android.models.custommetrics.CustomMetricValidation
import dev.healthlog.android.models.custommetrics.CustomMetricValidation.Failure
import dev.healthlog.android.models.custommetrics.bandStatus
import dev.healthlog.android.models.custommetrics.latestBandStatus
import dev.healthlog.android.models.custommetrics.latestDisplayValue
import dev.healthlog.android.models.custommetrics.targetBandDescription
import dev.healthlog.android.util.HLNumberFormat
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The range of a metric of one's own, how its values are written, and what the form refuses. */
class CustomMetricBandTests {
    private fun metric(low: Double? = null, high: Double? = null, unit: String = "kg", decimals: Int? = null) =
        CustomMetricDTO(id = "cm-1", name = "Grip", unit = unit, targetLow = low, targetHigh = high, decimals = decimals)

    private fun check(metric: CustomMetricDTO, vararg expected: Pair<Double?, CustomMetricBandStatus>) {
        for ((value, status) in expected) assertEquals("$value", status, metric.bandStatus(`for` = value))
    }

    @Test
    fun `a range with two ends, and both ends belong to it`() = check(
        metric(low = 40.0, high = 60.0),
        50.0 to CustomMetricBandStatus.inBand, 40.0 to CustomMetricBandStatus.inBand, 60.0 to CustomMetricBandStatus.inBand,
        39.9 to CustomMetricBandStatus.below, 60.1 to CustomMetricBandStatus.above,
    )

    @Test
    fun `one end alone`() {
        check(metric(low = 40.0), 39.9 to CustomMetricBandStatus.below, 40.0 to CustomMetricBandStatus.inBand, 10_000.0 to CustomMetricBandStatus.inBand)
        check(metric(high = 60.0), 60.1 to CustomMetricBandStatus.above, 60.0 to CustomMetricBandStatus.inBand, -50.0 to CustomMetricBandStatus.inBand)
    }

    @Test
    fun `nothing is said without a range or without a number`() {
        check(metric(), 50.0 to CustomMetricBandStatus.unknown)
        assertFalse(metric().hasTargetBand)
        check(
            metric(low = 40.0, high = 60.0),
            null to CustomMetricBandStatus.unknown, Double.NaN to CustomMetricBandStatus.unknown,
            Double.POSITIVE_INFINITY to CustomMetricBandStatus.unknown,
        )
        check(metric(low = 60.0, high = 40.0), 50.0 to CustomMetricBandStatus.unknown, 10.0 to CustomMetricBandStatus.unknown)
    }

    @Test
    fun `a range of one value`() = check(
        metric(low = 50.0, high = 50.0),
        50.0 to CustomMetricBandStatus.inBand, 49.9 to CustomMetricBandStatus.below, 50.1 to CustomMetricBandStatus.above,
    )

    @Test
    fun `an entry is judged by the range of today`() {
        val entry = CustomMetricEntryDTO(id = "e-1", customMetricId = "cm-1", value = 50.0, unit = "kg", measuredAt = "2026-07-02T07:30:00.000Z")
        assertEquals(CustomMetricBandStatus.inBand, entry.bandStatus(`in` = metric(low = 40.0, high = 60.0)))
        assertEquals(CustomMetricBandStatus.below, entry.bandStatus(`in` = metric(low = 55.0, high = 60.0)))
        val latest = CustomMetricLatestDTO(value = 70.0, unit = "kg", measuredAt = "2026-07-02T07:30:00.000Z")
        assertEquals(CustomMetricBandStatus.above, metric(low = 40.0, high = 60.0).copy(latest = latest).latestBandStatus)
    }

    @Test
    fun `how a value is written`() {
        assertEquals(CustomMetricFormat.absentPlaceholder, CustomMetricFormat.text(value = null, unit = "kg", decimals = null))
        assertTrue(CustomMetricFormat.text(value = 47.0, unit = "kg", decimals = 0).endsWith(" kg"))
        assertFalse(" " in CustomMetricFormat.text(value = 47.0, unit = "", decimals = 0))
        assertEquals(1, CustomMetricFormat.number(1.23456, decimals = 0).length)
        assertEquals(4, CustomMetricFormat.number(1.23456, decimals = 2).length)
        assertTrue(CustomMetricFormat.number(1.5, decimals = 99).length <= 10)
        assertEquals(1, CustomMetricFormat.number(1.5, decimals = -3).length)
    }

    @Test
    fun `the latest value keeps the unit it was logged with`() {
        val latest = CustomMetricLatestDTO(value = 47.0, unit = "kg", measuredAt = "2026-07-02T07:30:00.000Z")
        assertTrue(metric(unit = "lbs", decimals = 0).copy(latest = latest).latestDisplayValue.endsWith(" kg"))
    }

    @Test
    fun `the range in words`() {
        assertEquals("${HLNumberFormat.range("40", "60")} kg", metric(low = 40.0, high = 60.0, decimals = 0).targetBandDescription)
        assertEquals("≥ 40 kg", metric(low = 40.0, decimals = 0).targetBandDescription)
        assertEquals("≤ 60 kg", metric(high = 60.0, decimals = 0).targetBandDescription)
        assertNull(metric().targetBandDescription)
    }

    @Test
    fun `what the form refuses`() {
        fun validate(name: String = "Grip", unit: String = "kg", low: Double? = null, high: Double? = null, decimals: Int? = null) =
            CustomMetricValidation.validate(name = name, unit = unit, targetLow = low, targetHigh = high, decimals = decimals, description = null)
        assertNull(validate(low = 40.0, high = 60.0, decimals = 1))
        assertNull(validate(low = 50.0, high = 50.0))
        assertNull(validate(low = 40.0))
        assertEquals(Failure.nameEmpty, validate(name = "   "))
        assertEquals(Failure.unitEmpty, validate(unit = "  "))
        assertEquals(Failure.nameTooLong, validate(name = "a".repeat(121)))
        assertEquals(Failure.unitTooLong, validate(unit = "k".repeat(41)))
        assertEquals(Failure.invertedTargetBand, validate(low = 60.0, high = 40.0))
        assertEquals(Failure.decimalsOutOfRange, validate(decimals = 7))
        assertEquals(Failure.decimalsOutOfRange, validate(decimals = -1))
    }
}
