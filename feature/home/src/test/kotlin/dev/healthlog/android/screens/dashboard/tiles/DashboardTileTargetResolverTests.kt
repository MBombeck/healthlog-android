package dev.healthlog.android.screens.dashboard.tiles

import dev.healthlog.android.models.ComprehensiveDigest
import dev.healthlog.android.models.InsightsTargetsResponseDTO
import dev.healthlog.android.models.MetricKind
import dev.healthlog.android.models.MetricSummary
import dev.healthlog.android.models.UnitPreferences
import dev.healthlog.android.screens.RuleTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** The means and the target range of a tile. */
class DashboardTileTargetResolverTests : RuleTest() {
    private fun digest(vararg summaries: Pair<String, MetricSummary>) = ComprehensiveDigest(summaries = mapOf(*summaries))
    private fun averages(kind: MetricKind, digest: ComprehensiveDigest?) = DashboardTileTargetResolver.averages(kind, digest)
    private fun target(type: String, min: Double, max: Double, inRange: Int = 23, logged: Int = 30, insufficient: Boolean = false, unit: String = "kg") = InsightsTargetsResponseDTO(
        targets = listOf(
            InsightsTargetsResponseDTO.TargetItem(
                type = type, label = "x", current = 72.4, average30 = 72.8, trend = null, unit = unit, range = InsightsTargetsResponseDTO.TargetItem.Range(min, max), classification = null,
                source = "profile", daysInRange7d = 5, daysLogged7d = 7, daysInRange30d = inRange, daysLogged30d = logged, lastMetGoalAt = null, streakDays = 3,
                insufficientData = insufficient, consistency7d = emptyList(),
            ),
        ),
        pageSummary = InsightsTargetsResponseDTO.PageSummary(targetsMetThisWeek = 1, totalTargets = 1),
    )

    private fun band(kind: MetricKind, targets: InsightsTargetsResponseDTO?) = DashboardTileTargetResolver.targetBand(kind, targets, UnitPreferences.standard)

    @Test
    fun `the means are those of the digest, none for a pair and none without a value`() {
        val weight = digest("WEIGHT" to MetricSummary(avg7 = 72.4, avg30 = 72.8))
        assertEquals(DashboardTileTargetResolver.Averages(72.4, 72.8), averages(MetricKind.weight, weight))
        assertEquals(DashboardTileTargetResolver.Averages(null, 72.8), averages(MetricKind.weight, digest("WEIGHT" to MetricSummary(avg30 = 72.8))))
        assertNull(averages(MetricKind.weight, digest("WEIGHT" to MetricSummary())))
        assertNull(averages(MetricKind.pulse, weight) ?: averages(MetricKind.weight, null))
        assertNull("the systolic mean alone would mislead", averages(MetricKind.bloodPressure, digest("BLOOD_PRESSURE_SYS" to MetricSummary(avg7 = 124.0, avg30 = 126.0))))
    }

    @Test
    fun `the range carries the share the server counted`() {
        val band = band(MetricKind.weight, target("WEIGHT", 71.0, 74.0))
        assertEquals(listOf(77, "kg", "71", "74"), listOf(band?.pctInRange, band?.unit, band?.lowerLabel, band?.upperLabel))
        assertNull(band(MetricKind.weight, target("WEIGHT", 71.0, 74.0, insufficient = true)))
        assertNull(band(MetricKind.weight, target("WEIGHT", 71.0, 74.0, inRange = 0, logged = 0)))
        assertNull(band(MetricKind.bloodPressure, target("WEIGHT", 71.0, 74.0)) ?: band(MetricKind.weight, null))
    }

    @Test
    fun `the range of the resting pulse never stands on the plain pulse`() {
        val targets = target("PULSE", 61.0, 77.0, inRange = 30, unit = "bpm")
        val resting = band(MetricKind.restingHeartRate, targets)
        assertEquals(listOf("61", "77", 100), listOf(resting?.lowerLabel, resting?.upperLabel, resting?.pctInRange))
        assertNull(band(MetricKind.pulse, targets))
        val both = digest("PULSE" to MetricSummary(count = 400, avg7 = 80.0, avg30 = 81.0), "RESTING_HEART_RATE" to MetricSummary(count = 30, avg7 = 72.0, avg30 = 71.0))
        assertEquals(80.0 to 72.0, averages(MetricKind.pulse, both)?.avg7 to averages(MetricKind.restingHeartRate, both)?.avg7)
    }
}
