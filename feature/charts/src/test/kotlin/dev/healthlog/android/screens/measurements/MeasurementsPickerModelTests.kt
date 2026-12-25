package dev.healthlog.android.screens.measurements

import dev.healthlog.android.models.MetricKind
import dev.healthlog.android.screens.insights.InsightsMetricCategory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MeasurementsPickerModelTests {
    private fun sections(vararg kinds: MetricKind) = MeasurementsPickerModel.sections(kinds.toSet())

    @Test
    fun `only kinds with data stand in the list`() {
        assertTrue(sections().isEmpty())
        assertEquals(setOf(MetricKind.weight, MetricKind.pulse), MeasurementsPickerModel.orderedKinds(setOf(MetricKind.weight, MetricKind.pulse)).toSet())
        assertEquals(listOf("core"), sections(MetricKind.weight).map { it.id })
    }

    @Test
    fun `those that stand by themselves come first, in the order of the kinds`() {
        val core = sections(MetricKind.sleep, MetricKind.weight, MetricKind.bloodPressure).single()
        assertNull(core.category)
        assertEquals(listOf(MetricKind.weight, MetricKind.bloodPressure, MetricKind.sleep), core.kinds)
    }

    @Test
    fun `the others stand in their groups, in the order of the groups`() {
        assertEquals(setOf("heart", "body"), sections(MetricKind.hrv, MetricKind.muscleMass).map { it.id }.toSet())
        val ordered = sections(MetricKind.muscleMass, MetricKind.spo2, MetricKind.weight)
        assertEquals("core", ordered.first().id)
        val groups = ordered.mapNotNull { it.category }
        assertEquals(groups.sorted(), groups)
        assertTrue(InsightsMetricCategory.vitals in groups && InsightsMetricCategory.body in groups)
    }
}
