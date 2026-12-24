package dev.healthlog.android.screens.dashboard

import dev.healthlog.android.models.ComprehensiveDigest
import dev.healthlog.android.models.DashboardMetric
import dev.healthlog.android.models.MetricKind
import dev.healthlog.android.models.MetricSummary
import dev.healthlog.android.models.TrendIndicator
import dev.healthlog.android.screens.dashboard.tiles.DashboardPulseTileSource
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** From `DashboardPulseTileSourceTests.swift`: everything on the tile of the pulse speaks of one series. */
class DashboardPulseTileSourceTests {
    private fun metric(kind: MetricKind, latest: Double?, sparkline: List<Double> = emptyList(), measure: MetricKind? = null) = DashboardMetric(
        id = kind.rawValue, kind = kind, title = kind.rawValue, latestValue = latest, secondaryValue = null, unit = "bpm",
        trend = TrendIndicator.flat, sparkline = sparkline, updatedAt = null, pulseMeasure = measure,
    )

    private fun digest(resting: Int?) = ComprehensiveDigest(
        summaries = listOfNotNull(
            "PULSE" to MetricSummary(count = 400, avg7 = 80.0, avg30 = 81.0),
            resting?.let { "RESTING_HEART_RATE" to MetricSummary(count = it, avg7 = 72.0, avg30 = 71.0) },
        ).toMap(),
    )

    private val weight = metric(MetricKind.weight, 72.4)
    private val pulse = metric(MetricKind.pulse, 80.0, listOf(78.0, 84.0, 80.0))
    private val resting = metric(MetricKind.restingHeartRate, 72.0, listOf(71.0, 73.0, 72.0))

    /** Whose place it is, and which kind stands in it. */
    private fun slots(metrics: List<DashboardMetric>, digest: ComprehensiveDigest?, pulseTileVisible: Boolean = true): List<Pair<MetricKind, MetricKind>> =
        DashboardPulseTileSource.slots(`for` = metrics, digest = digest, pulseTileVisible = pulseTileVisible).map { it.layoutKind to it.metric.kind }

    @Test
    fun hasRestingDataFromSummaries() {
        assertTrue(DashboardPulseTileSource.hasRestingData(digest(resting = 3)))
        assertFalse(DashboardPulseTileSource.hasRestingData(digest(resting = 0)))
        assertFalse(DashboardPulseTileSource.hasRestingData(digest(resting = null)))
        assertFalse(DashboardPulseTileSource.hasRestingData(null))
    }

    @Test
    fun restingAndRawShowsRestingInPulseSlot() {
        assertEquals(
            listOf(MetricKind.weight to MetricKind.weight, MetricKind.pulse to MetricKind.restingHeartRate),
            slots(listOf(weight, pulse, resting), digest(resting = 30)),
        )
        val shown = DashboardPulseTileSource.slots(`for` = listOf(weight, pulse, resting), digest = digest(resting = 30), pulseTileVisible = true)[1].metric
        assertEquals(72.0 to listOf(71.0, 73.0, 72.0), shown.latestValue to shown.sparkline)
    }

    @Test
    fun rawOnlyKeepsPulse() = assertEquals(
        listOf(MetricKind.weight, MetricKind.pulse, MetricKind.restingHeartRate).map { it to it },
        slots(listOf(weight, pulse, resting), digest(resting = null)),
    )

    @Test
    fun restingOnlyShowsResting() = assertEquals(
        listOf(MetricKind.pulse to MetricKind.restingHeartRate),
        slots(listOf(metric(MetricKind.pulse, null), resting), digest(resting = 30)),
    )

    @Test
    fun noDigestKeepsIdentity() =
        assertEquals(listOf(MetricKind.pulse, MetricKind.restingHeartRate).map { it to it }, slots(listOf(pulse, resting), digest = null))

    @Test
    fun hiddenPulseTileKeepsRestingStandalone() = assertEquals(
        listOf(MetricKind.pulse, MetricKind.restingHeartRate).map { it to it },
        slots(listOf(pulse, resting), digest(resting = 30), pulseTileVisible = false),
    )

    @Test
    fun missingRestingMetricKeepsPulse() =
        assertEquals(listOf(MetricKind.weight, MetricKind.pulse).map { it to it }, slots(listOf(weight, pulse), digest(resting = 30)))
}
