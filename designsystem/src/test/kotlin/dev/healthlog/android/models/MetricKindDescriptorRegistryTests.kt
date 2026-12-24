package dev.healthlog.android.models

import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** From `MetricKindDescriptorRegistryTests.swift`: every kind has a name, a sign and a form of its own. */
class MetricKindDescriptorRegistryTests {
    @Test
    fun `every kind is described, once`() {
        val undescribed = MetricKind.entries.filter { it !in MetricKindDescriptor.catalog }
        assertEquals(emptyList<MetricKind>(), undescribed)
        val fallback = MetricKind.entries.filter { it.descriptor.sfSymbol == "questionmark.circle" }
        assertEquals("the neutral form is for nobody", emptyList<MetricKind>(), fallback)
    }

    @Test
    fun `an event says that the day is what matters, a score that it was computed`() {
        assertEquals(MetricKindDescriptor.FormatStyle.signedDecimal1, MetricKind.bodyTemperatureDeviation.descriptor.formatStyle)
        assertEquals(MetricKindDescriptor.TileRenderHint.dualValue, MetricKind.bloodPressure.descriptor.renderHint)
        assertEquals(MetricKindDescriptor.TileRenderHint.sleepDuration, MetricKind.sleep.descriptor.renderHint)
        assertTrue(MetricKind.phq9Score.descriptor.supportsDrillDown)
    }

    @Test
    fun `a distance from the baseline has its sign, and none at zero`() {
        fun text(value: Double) = MetricKindDescriptor.formatSignedDecimal1(value, Locale.US)
        assertEquals("+0.3", text(0.34))
        assertEquals("−0.4", text(-0.36))
        assertEquals("0.0", text(-0.04))
    }
}
