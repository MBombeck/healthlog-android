package dev.healthlog.android.screens.insights

import dev.healthlog.android.models.DashboardMetric
import dev.healthlog.android.models.MetricKind
import dev.healthlog.android.screens.RuleTest
import dev.healthlog.android.screens.insights.sub.InsightsVitalsDashboard
import dev.healthlog.android.util.hlJson
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class InsightsVitalsDashboardTests : RuleTest() {
    private fun metric(kind: MetricKind, value: Double?, line: String = ""): DashboardMetric =
        hlJson.decodeFromString("""{"id":"x","kind":"${kind.rawValue}","title":"x","latestValue":$value,"unit":"","trend":"down","sparkline":[$line],"updatedAt":null}""")

    @Test
    fun `the vital signs that have a value, in the order of the web app`() {
        val tiles = InsightsVitalsDashboard.tiles(
            listOf(
                metric(MetricKind.weight, 72.4), metric(MetricKind.steps, 8000.0), metric(MetricKind.spo2, 98.0), metric(MetricKind.hrv, null),
                metric(MetricKind.bloodPressure, 120.0), metric(MetricKind.restingHeartRate, 58.0, "60,59,58"),
            ),
        )
        assertEquals(listOf(MetricKind.restingHeartRate, MetricKind.spo2, MetricKind.weight), tiles.map { it.kind })
        assertEquals(listOf(60.0, 59.0, 58.0), tiles.first().series)
        assertTrue(tiles.first().accessibilityLabel, "58" in tiles.first().accessibilityLabel)
        assertTrue(InsightsVitalsDashboard.tiles(emptyList()).isEmpty())
    }

    @Test
    fun `the row of the variability takes the measure of the account and opens its page`() {
        val pool = listOf(metric(MetricKind.hrv, 44.0), metric(MetricKind.hrvRMSSD, 31.0))
        val tile = InsightsVitalsDashboard.tiles(pool, hrvMeasure = MetricKind.hrvRMSSD).single()
        assertEquals(31.0, tile.displayValue)
        assertEquals(MetricKind.hrv, tile.kind)
    }
}
