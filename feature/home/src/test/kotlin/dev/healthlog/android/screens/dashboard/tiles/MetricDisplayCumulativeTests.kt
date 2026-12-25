package dev.healthlog.android.screens.dashboard.tiles

import dev.healthlog.android.designsystem.TrendChip
import dev.healthlog.android.models.DashboardMetric
import dev.healthlog.android.models.EmptyReason
import dev.healthlog.android.models.Measurement
import dev.healthlog.android.models.MeasurementSource
import dev.healthlog.android.models.MeasurementValue
import dev.healthlog.android.models.MetricDataState
import dev.healthlog.android.models.MetricKind
import dev.healthlog.android.models.TrendDirectionSentiment
import dev.healthlog.android.models.TrendIndicator
import dev.healthlog.android.models.isCumulative
import dev.healthlog.android.screens.RuleTest
import dev.healthlog.android.util.Calendar
import dev.healthlog.android.util.localized
import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** What a tile shows from its summary and its readings. */
class MetricDisplayCumulativeTests : RuleTest() {
    private val calendar = Calendar(berlin)
    private fun metric(kind: MetricKind, latest: Double? = null, secondary: Double? = null, updatedAt: Instant? = null) = DashboardMetric(
        id = kind.rawValue, kind = kind, title = "x", latestValue = latest, secondaryValue = secondary, unit = "", trend = TrendIndicator.up, sparkline = listOf(1.0, 2.0, 3.0), updatedAt = updatedAt,
    )

    private fun reading(at: String, value: Double, kind: MetricKind = MetricKind.steps, source: MeasurementSource = MeasurementSource.appleHealth, id: String = at) =
        Measurement(id = id, kind = kind, recordedAt = Instant.parse(at), value = MeasurementValue.Scalar(value), source = source)

    private fun ready(vararg readings: Measurement) = MetricDataState.Ready(latest = readings.last(), samples = readings.toList())
    private fun display(kind: MetricKind, state: MetricDataState, latest: Double? = null, live: Double? = null, updatedAt: Instant? = null) =
        MetricDisplay.of(metric(kind, latest, updatedAt = updatedAt), state, now, calendar, liveTodayStepsOverride = live)

    @Test
    fun `only what counts up over the day is added up`() {
        assertTrue(MetricKind.steps.isCumulative)
        for (kind in listOf(MetricKind.weight, MetricKind.bloodPressure, MetricKind.pulse, MetricKind.sleep, MetricKind.bodyFat)) assertFalse(kind.isCumulative)
    }

    @Test
    fun `the readings of today are one figure, those of yesterday are not in it`() {
        val state = ready(reading("2026-11-29T11:00:00Z", 12_345.0), reading("2026-11-30T03:00:00Z", 2400.0), reading("2026-11-30T07:00:00Z", 3200.0))
        val today = display(MetricKind.steps, state)
        assertEquals("5,600" to null, today.valueText to today.totalDay)
    }

    @Test
    fun `two sources that write one day are not added up`() {
        fun row(source: MeasurementSource, value: Double, hour: Int) = reading("2026-11-30T0$hour:00:00Z", value, MetricKind.activeEnergy, source, id = "$source$hour")
        val doubled = listOf(row(MeasurementSource.appleHealth, 300.0, 1), row(MeasurementSource.appleHealth, 220.0, 7), row(MeasurementSource.oura, 505.0, 8))
        assertEquals(520.0, MetricDisplay.cumulativeTodaySum(doubled, now, calendar))
        assertNull(MetricDisplay.cumulativeTodaySum(emptyList(), now, calendar))
    }

    @Test
    fun `a day without steps yet shows the last day by its name, never a zero`() {
        val yesterday = display(MetricKind.steps, ready(reading("2026-11-29T11:00:00Z", 7000.0)))
        assertEquals("7,000" to localized("Yesterday"), yesterday.valueText to yesterday.totalDay)
        assertEquals("the count of this phone goes first", "812", display(MetricKind.steps, ready(reading("2026-11-29T11:00:00Z", 7000.0)), live = 812.0).valueText)
    }

    @Test
    fun `a day the server counted from another source beats the count of this phone`() {
        val counted = reading("2026-11-30T05:00:00Z", 9000.0, source = MeasurementSource.garmin, id = "day:2026-11-30")
        assertNull(MetricDisplay.liveTodaySteps(812.0, listOf(counted), now, calendar))
        assertEquals(812.0, MetricDisplay.liveTodaySteps(812.0, emptyList(), now, calendar))
    }

    @Test
    fun `an old reading says how old it is, from seven days on`() {
        assertNull(MetricDisplay.recencyLine(now.minusSeconds(6 * 86_400L), now, calendar))
        assertEquals(localized("Last measurement %lld days ago", 7), MetricDisplay.recencyLine(now.minusSeconds(7 * 86_400L), now, calendar))
    }

    /** From `HLDashboardTileEmptyValueTests`. */
    @Test
    fun `what is settled and empty is a dash, before that the summary paints the first frame`() {
        for (kind in listOf(MetricKind.steps, MetricKind.restingHeartRate)) {
            val none = display(kind, MetricDataState.Empty(EmptyReason.NoData), latest = 58.0)
            assertTrue(none.isEmptyForDisplay && none.valueText == "—")
        }
        val old = display(MetricKind.restingHeartRate, MetricDataState.Empty(EmptyReason.OutsideRange(now.minusSeconds(20 * 86_400L))), latest = 58.0)
        assertEquals("—" to localized("Last measurement %lld days ago", 20), old.valueText to old.secondaryLine)
        assertEquals("58", display(MetricKind.restingHeartRate, MetricDataState.Unknown, latest = 58.0).valueText)
    }

    /** From `F1DisplayFixesTests`: half a blood pressure is none. */
    @Test
    fun `half a blood pressure is none`() {
        fun shown(secondary: Double?) = MetricDisplay.of(metric(MetricKind.bloodPressure, 128.0, secondary), MetricDataState.Unknown, now, calendar)
        assertTrue(shown(null).isEmptyForDisplay)
        assertEquals("128/82", shown(82.0).valueText)
    }

    /** From `HLDashboardTileSparklineResolutionTests`. */
    @Test
    fun `the course with more points stands, and none beside a dash`() {
        val summary = listOf(1.0, 2.0, 3.0)
        assertEquals(summary, HLDashboardTile.resolveSparklineValues(summary, MetricDataState.Unknown, MetricKind.weight))
        val readings = (1..5).map { reading("2026-11-2${it}T07:00:00Z", 70.0 + it, MetricKind.weight) }
        assertEquals(5, HLDashboardTile.resolveSparklineValues(summary, ready(*readings.toTypedArray()), MetricKind.weight).size)
        assertEquals(summary, HLDashboardTile.resolveSparklineValues(summary, ready(readings[0]), MetricKind.weight))
        assertTrue(HLDashboardTile.drawnSparkline(summary, "—", isEmpty = false).isEmpty() && HLDashboardTile.drawnSparkline(summary, "72", isEmpty = true).isEmpty())
        assertEquals(summary, HLDashboardTile.drawnSparkline(summary, "72", isEmpty = false))
    }

    /** From `HLDashboardTileStateTests` and `WeightTrendServerVerdictTests`. */
    @Test
    fun `the arrow is the server's, and so is its colour`() {
        val weight = metric(MetricKind.weight, 72.4)
        assertEquals(TrendIndicator.up, weight.dashboardTrend)
        assertEquals(TrendIndicator.unknown, weight.copy(trend = TrendIndicator.unknown).dashboardTrend)
        assertEquals("a window the server left open draws no arrow", TrendIndicator.unknown, weight.copy(deliversTrendWindow = true).dashboardTrend)
        assertEquals(TrendChip.Mode.Neutral, TileTrendVerdicts.none.mode(weight))
        fun mode(targets: Map<String, TrendDirectionSentiment> = emptyMap(), directions: Map<String, TrendDirectionSentiment> = emptyMap(), trend: TrendDirectionSentiment? = null) =
            TileTrendVerdicts(targets, directions, trend).mode(weight)
        val (target, snapshot, own) = Triple(TrendDirectionSentiment.upBad, TrendDirectionSentiment.upGood, TrendDirectionSentiment.hold)
        assertEquals(TrendChip.Mode.ServerSentiment(target), mode(mapOf("WEIGHT" to target), mapOf("WEIGHT" to snapshot), own))
        assertEquals(TrendChip.Mode.ServerSentiment(snapshot), mode(directions = mapOf("WEIGHT" to snapshot), trend = own))
        assertEquals(TrendChip.Mode.ServerSentiment(own), mode(trend = own))
        assertEquals("a word nobody knows gives way", TrendChip.Mode.ServerSentiment(own), mode(mapOf("WEIGHT" to TrendDirectionSentiment.unknown), trend = own))
    }
}
