package dev.healthlog.android.screens.dashboard.tiles

import dev.healthlog.android.models.DashboardMetric
import dev.healthlog.android.models.EmptyReason
import dev.healthlog.android.models.Measurement
import dev.healthlog.android.models.MeasurementSource
import dev.healthlog.android.models.MeasurementValue
import dev.healthlog.android.models.MetricDataState
import dev.healthlog.android.models.MetricKind
import dev.healthlog.android.models.TrendIndicator
import dev.healthlog.android.screens.RuleTest
import dev.healthlog.android.util.Calendar
import dev.healthlog.android.util.localized
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** From `MetricDisplayTests.swift`: the figure of a tile, the line under it, and whether it counts as empty. */
class MetricDisplayTests : RuleTest() {
    private val calendar = Calendar(berlin)

    private fun ready(kind: MetricKind, value: MeasurementValue, daysAgo: Long = 1) =
        Measurement(id = "a", kind = kind, recordedAt = now.minusSeconds(daysAgo * 86_400), value = value, source = MeasurementSource.manual).let { MetricDataState.Ready(latest = it, samples = listOf(it)) }

    private fun shown(kind: MetricKind, state: MetricDataState, latest: Double? = null, secondary: Double? = null): Triple<String, String?, Boolean> {
        val metric = DashboardMetric(kind.rawValue, kind, kind.rawValue, latest, secondary, "", TrendIndicator.flat, emptyList(), null)
        return MetricDisplay.of(metric, state, now, calendar).let { Triple(it.valueText, it.secondaryLine, it.isEmptyForDisplay) }
    }

    private val noData get() = Triple("—", localized("No data yet"), true)

    @Test
    fun `a reading is its figure, a blood pressure both of them`() {
        assertEquals(Triple("64", null, false), shown(MetricKind.pulse, ready(MetricKind.pulse, MeasurementValue.Scalar(64.0)), 64.0))
        val pressure = ready(MetricKind.bloodPressure, MeasurementValue.BloodPressure(systolic = 124.0, diastolic = 81.0))
        assertEquals(Triple("124/81", null, false), shown(MetricKind.bloodPressure, pressure, 124.0, 81.0))
    }

    @Test
    fun `half a blood pressure is no figure`() {
        val half = ready(MetricKind.bloodPressure, MeasurementValue.BloodPressure(systolic = 124.0, diastolic = 0.0))
        assertEquals(noData, shown(MetricKind.bloodPressure, half, 124.0))
        val (value, _, isEmpty) = shown(MetricKind.bloodPressure, MetricDataState.Unknown, 124.0)
        assertEquals("—" to true, value to isEmpty)
    }

    @Test
    fun `an old reading says how old it is, a clock that is ahead says nothing`() {
        fun line(daysAgo: Long) = shown(MetricKind.weight, ready(MetricKind.weight, MeasurementValue.Scalar(72.4), daysAgo), 72.4)
        assertEquals(localized("Last measurement %lld days ago", 21) to false, line(21).let { it.second to it.third })
        assertNull(line(MetricDisplay.recencyHintThresholdDays - 1L).second)
        assertNull(MetricDisplay.recencyLine(now.plusSeconds(2 * 86_400L), now, calendar))
    }

    @Test
    fun `without a figure the line says why`() {
        fun empty(reason: EmptyReason) = shown(MetricKind.weight, MetricDataState.Empty(reason))
        assertEquals(noData, empty(EmptyReason.NoData))
        assertEquals(Triple("—", localized("No measurements for the selected source"), true), empty(EmptyReason.SourceFiltered))
        assertEquals(Triple("—", localized("Last measurement %lld days ago", 21), true), empty(EmptyReason.OutsideRange(now.minusSeconds(21 * 86_400L))))
        val ahead = empty(EmptyReason.OutsideRange(now.plusSeconds(2 * 86_400L)))
        assertEquals("never a negative number", false, "-" in ahead.second.orEmpty())
    }

    @Test
    fun `before the readings are here the summary speaks`() {
        assertEquals(Triple("72", null, false), shown(MetricKind.pulse, MetricDataState.Unknown, 72.0))
        val (value, _, isEmpty) = shown(MetricKind.pulse, MetricDataState.Loading)
        assertEquals("—" to true, value to isEmpty)
    }
}
