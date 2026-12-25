package dev.healthlog.android.screens.insights

import dev.healthlog.android.models.AlertLevel
import dev.healthlog.android.models.ComprehensiveDigest
import dev.healthlog.android.models.CorrelationStat
import dev.healthlog.android.models.CorrelationStrength
import dev.healthlog.android.models.HealthAlert
import dev.healthlog.android.models.UnitPreferences
import dev.healthlog.android.models.WeightBPPoint
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class CorrelationsPanelTests {
    private fun digest(points: Int, days: Int? = points) = ComprehensiveDigest(
        weightBpCorrelation = days?.let { CorrelationStat(0.4, CorrelationStrength.moderat, it) }, scatterData = List(points) { WeightBPPoint(78.0 + it, 130.0 + it) },
    )

    private fun shows(digest: ComprehensiveDigest, pairs: Set<CorrelationPair> = CorrelationPair.entries.toSet()) = CorrelationsPanel(digest, UnitPreferences.standard, pairs).hasAnyCard

    @Test
    fun `five days make a cloud, and it needs its figure`() {
        assertEquals(false, shows(ComprehensiveDigest()))
        assertEquals(false, shows(digest(points = 3, days = 4)))
        assertEquals(true, shows(digest(points = 5, days = 6)))
        assertEquals("points without the figure", false, shows(digest(points = 5, days = null)))
    }

    @Test
    fun `a page shows the pairs that are its own`() {
        assertEquals(true, shows(digest(6), setOf(CorrelationPair.weightBp)))
        assertEquals(false, shows(digest(6), setOf(CorrelationPair.moodPulse)))
        assertEquals(false, shows(digest(6), setOf(CorrelationPair.bpMedication)))
    }

    @Test
    fun `an answer without anything is none, one signal is enough`() {
        assertNull(ComprehensiveDigest().nonEmpty)
        assertNull(ComprehensiveDigest(scatterData = emptyList(), moodBpScatterData = emptyList(), alerts = emptyList()).nonEmpty)
        for (one in listOf(
            ComprehensiveDigest(bmi = 22.0), ComprehensiveDigest(dataSpanDays = 0), ComprehensiveDigest(hasProvider = false), ComprehensiveDigest(totalMeasurements = 0),
            ComprehensiveDigest(alerts = listOf(HealthAlert(AlertLevel.info, "x", "y"))),
        )) assertNotNull("$one", one.nonEmpty)
    }
}
