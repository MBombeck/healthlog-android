package dev.healthlog.android.designsystem

import dev.healthlog.android.models.HLUnitPreference
import dev.healthlog.android.models.MetricKind
import dev.healthlog.android.models.MetricKindDescriptor
import dev.healthlog.android.models.MetricValueFormatter
import dev.healthlog.android.models.UnitPreferences
import dev.healthlog.android.models.descriptor
import dev.healthlog.android.models.transform
import dev.healthlog.android.screens.charts.MetricChartScale
import java.util.Locale
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test

/** How exact a metric is belongs to the metric: a tile, a list and a chart show the same number. */
class MetricPrecisionTests {
    private val language = Locale.getDefault()

    @Before
    fun english() = Locale.setDefault(Locale.US)

    @After
    fun restore() = Locale.setDefault(language)

    private fun text(value: Double, kind: MetricKind, units: UnitPreferences = UnitPreferences.standard) = MetricValueFormatter.formatScalar(value, kind, units)

    @Test
    fun `the second place counts where the limit is a half`() {
        assertEquals("0.54", text(0.54, MetricKind.waistToHeight))
        assertEquals("1.24", text(1.24, MetricKind.walkingSpeed))
        assertEquals("0.71", text(0.71, MetricKind.walkingStepLength))
        assertEquals("3.42", text(3.42, MetricKind.fev1))
        // The unit of the account decides before the metric does.
        assertEquals("2.8", text(1.24, MetricKind.walkingSpeed, UnitPreferences.standard.copy(system = HLUnitPreference.imperial)))
    }

    @Test
    fun `every metric is as exact as its descriptor says`() {
        for (kind in MetricKind.entries) {
            // Not described yet, or shown with the places of its unit.
            if (kind.descriptor.sfSymbol == "questionmark.circle" || UnitPreferences.standard.transform(kind).fractionDigits != null) continue
            val places = if (kind.descriptor.formatStyle == MetricKindDescriptor.FormatStyle.decimal2) 2 else 1
            assertEquals(kind.name, HLValueFormat.number(1.24, fractionDigits = 0..places), text(1.24, kind))
        }
    }

    /** Every line of an axis says where it stands: no number twice, none rounded away. */
    @Test
    fun `the labels of an axis are its ticks`() {
        val spans = listOf(36.2 to 37.1, 0.69 to 0.74, 0.49 to 0.53, 5.2 to 6.1, 24.1 to 25.0, 0.01 to 0.09, 60.0 to 140.0, 71.0 to 75.0)
        for ((low, high) in spans) {
            val domain = MetricChartScale.yDomain(listOf(low, high))
            val ticks = chartTicks(domain, MetricChartScale.tickStep(domain), DynamicTypeSize.large)
            val labels = ticks.map { HLChartAxis.valueLabel(it, null) }
            assertEquals("$low to $high: $labels", labels.size, labels.toSet().size)
            ticks.zip(labels).forEach { (tick, label) -> assertEquals("$low to $high: $labels", tick, label.replace(",", "").toDouble(), 1e-6) }
        }
    }
}
