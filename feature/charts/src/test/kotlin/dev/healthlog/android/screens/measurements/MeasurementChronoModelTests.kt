package dev.healthlog.android.screens.measurements

import dev.healthlog.android.models.Measurement
import dev.healthlog.android.models.MeasurementSource
import dev.healthlog.android.models.MeasurementValue
import dev.healthlog.android.models.MetricKind
import dev.healthlog.android.models.UnitPreferences
import dev.healthlog.android.screens.ScreensTest
import dev.healthlog.android.screens.insights.InsightsMetricCategory
import dev.healthlog.android.screens.measurements.MeasurementChronoModel.ChronoEntry
import dev.healthlog.android.screens.measurements.MeasurementChronoModel.ChronoFilter
import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MeasurementChronoModelTests : ScreensTest() {
    private val base = Instant.ofEpochSecond(1_700_000_000)

    private fun row(kind: MetricKind, id: String, seconds: Long = 0, value: Double = 1.0, source: MeasurementSource = MeasurementSource.manual) =
        Measurement(id, kind, base.plusSeconds(seconds), MeasurementValue.Scalar(value), source = source)

    private fun ids(rows: List<Measurement>, filter: ChronoFilter = ChronoFilter.All) = MeasurementChronoModel.rows(rows, filter).map { it.id }
    private fun entries(rows: List<Measurement>) = MeasurementChronoModel.entries(rows, ChronoFilter.All)

    private val three = listOf(row(MetricKind.weight, "w"), row(MetricKind.hrv, "h"), row(MetricKind.muscleMass, "m"))

    @Test
    fun `the strip has all, general and the groups with data, in their order`() {
        assertTrue(MeasurementChronoModel.chips(emptyList()).isEmpty())
        assertEquals(
            listOf(ChronoFilter.All, ChronoFilter.Core, ChronoFilter.Category(InsightsMetricCategory.body), ChronoFilter.Category(InsightsMetricCategory.heart)),
            MeasurementChronoModel.chips(three),
        )
        assertTrue(ChronoFilter.Core !in MeasurementChronoModel.chips(three.drop(1)))
    }

    @Test
    fun `the newest first, one time by id, a group only with its kinds`() {
        assertEquals(listOf("new", "mid", "old"), ids(listOf(row(MetricKind.weight, "old"), row(MetricKind.pulse, "new", 3600), row(MetricKind.hrv, "mid", 1800))))
        assertEquals(listOf("c", "b", "a"), ids(listOf(row(MetricKind.weight, "a"), row(MetricKind.pulse, "c"), row(MetricKind.hrv, "b"))))
        assertEquals(listOf("h"), ids(three, ChronoFilter.Category(InsightsMetricCategory.heart)))
        assertEquals(listOf("w"), ids(three, ChronoFilter.Core))
    }

    @Test
    fun `the stages of a night stand under sleep and not under all`() {
        val rows = listOf(row(MetricKind.weight, "w"), row(MetricKind.sleep, "stage-1", 60), row(MetricKind.sleep, "stage-2", 120))
        assertEquals(listOf("w"), ids(rows))
        assertEquals(listOf("w"), entries(rows).map { it.id })
        assertTrue(ids(rows, MeasurementChronoModel.filter(MetricKind.sleep)).containsAll(listOf("stage-1", "stage-2")))
    }

    private fun pulses(vararg values: Double) = values.mapIndexed { index, value -> row(MetricKind.pulse, "p$index", index.toLong(), value) }
    private fun label(rows: List<Measurement>) = MeasurementChronoModel.collapsedValueLabel(entries(rows).single().samples, MetricKind.pulse.unit)

    @Test
    fun `readings of a watch within one minute are one line and none is lost`() {
        val same = pulses(*DoubleArray(10) { 46.0 })
        assertEquals(10, (entries(same).single() as ChronoEntry.Collapsed).samples.size)
        assertEquals("46 bpm (10×)", label(same))
        assertEquals("45 bis 48 bpm (3×)", label(pulses(45.0, 48.0, 45.0)))
        val all = same + row(MetricKind.weight, "w", value = 80.0)
        assertEquals(all.map { it.id }.toSet(), entries(all).flatMap { it.samples }.map { it.id }.toSet())
    }

    @Test
    fun `one reading, another minute, another kind and what no watch takes stay lines of their own`() {
        fun singles(rows: List<Measurement>) = entries(rows).count { it is ChronoEntry.Single }
        assertEquals(1, singles(pulses(46.0)))
        assertEquals(2, singles(listOf(row(MetricKind.pulse, "a"), row(MetricKind.pulse, "b", 120))))
        assertEquals(2, singles(listOf(row(MetricKind.weight, "a"), row(MetricKind.weight, "b", 1))))
        val mixed = entries((0L..2L).map { row(MetricKind.respiratoryRate, "r$it", it, 14.0) } + row(MetricKind.pulse, "px", 5))
        assertEquals(listOf(1, 3), mixed.map { it.samples.size })
    }

    @Test
    fun `only one reading of the person's own can be changed from its line`() {
        assertEquals("own", ChronoEntry.Single(row(MetricKind.weight, "own")).editableMeasurement?.id)
        assertNull(ChronoEntry.Single(row(MetricKind.weight, "sum", source = MeasurementSource.computed)).editableMeasurement)
        assertNull(entries(pulses(46.0, 47.0)).single().editableMeasurement)
        val changed = MeasurementChronoModel.replacing(row(MetricKind.weight, "w", value = 81.0), "w", three)
        assertEquals(listOf(81.0, 1.0, 1.0), changed.map { it.value.primaryComponent })
    }

    @Test
    fun `the value stands with its unit`() {
        fun text(measurement: Measurement) = MeasurementChronoModel.formattedValue(measurement, UnitPreferences.standard)
        assertEquals("82,4 kg", text(row(MetricKind.weight, "w", value = 82.4)))
        assertEquals("120/80 mmHg", text(Measurement("bp", MetricKind.bloodPressure, base, MeasurementValue.BloodPressure(120.0, 80.0))))
    }
}
