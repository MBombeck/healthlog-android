package dev.healthlog.android.screens.measure

import dev.healthlog.android.models.BloodPressureUnit
import dev.healthlog.android.models.GlucoseContext
import dev.healthlog.android.models.GlucoseUnit
import dev.healthlog.android.models.Measurement
import dev.healthlog.android.models.MeasurementSource
import dev.healthlog.android.models.MeasurementValue
import dev.healthlog.android.models.MetricKind
import dev.healthlog.android.models.UnitPreferences
import dev.healthlog.android.models.WeightUnit
import dev.healthlog.android.screens.ScreensTest
import dev.healthlog.android.screens.measure.MeasureLastValueDeviation.Threshold
import dev.healthlog.android.util.Calendar
import java.time.Instant
import java.time.LocalDateTime
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** What the form knows of a person's habits, by the rules of the web's form. */
class MeasureEntryAssistTests : ScreensTest() {
    private var count = 0

    private fun at(hour: Int, minute: Int = 0, day: Int = 20): Instant = LocalDateTime.of(2026, 11, day, hour, minute).atZone(berlin).toInstant()

    private fun row(kind: MetricKind, value: Double, at: Instant = at(8), source: MeasurementSource = MeasurementSource.manual, context: GlucoseContext? = null, id: String = "m-${count++}") =
        Measurement(id, kind, at, MeasurementValue.Scalar(value), source = source, glucoseContext = context)

    private fun pressure(systolic: Double, diastolic: Double, at: Instant = at(8)) =
        Measurement("bp-${count++}", MetricKind.bloodPressure, at, MeasurementValue.BloodPressure(systolic, diastolic))

    // MARK: - Far from the last value

    @Test
    fun `the thresholds are those of the web`() {
        val table = MeasureLastValueDeviation.thresholds
        val fifteen = listOf(MetricKind.bodyWater, MetricKind.boneMass, MetricKind.fatMass, MetricKind.fatFreeMass, MetricKind.leanBodyMass, MetricKind.muscleMass)
        val expected = fifteen.associateWith<MetricKind, Threshold> { Threshold.Relative(0.15) } + mapOf(
            MetricKind.weight to Threshold.Relative(0.1), MetricKind.bodyFat to Threshold.Absolute(8.0), MetricKind.pulse to Threshold.Relative(0.5),
            MetricKind.restingHeartRate to Threshold.Relative(0.3), MetricKind.spo2 to Threshold.Absolute(6.0), MetricKind.bodyTemperature to Threshold.Absolute(1.5),
            MetricKind.waistCircumference to Threshold.Relative(0.1), MetricKind.gripStrength to Threshold.Relative(0.3),
        )
        assertEquals("glucose, pain and the variability move far as a matter of course", expected, table)
        assertEquals(Threshold.Relative(0.3), MeasureLastValueDeviation.bloodPressure)
    }

    @Test
    fun `only what is beyond the threshold is asked about`() {
        fun far(kind: MetricKind, last: Double, typed: Double?) = MeasureLastValueDeviation.deviates(kind, typed, row(kind, last))
        assertTrue(far(MetricKind.weight, 82.3, 8.23))
        assertFalse(far(MetricKind.weight, 82.3, 90.0))
        assertFalse(far(MetricKind.weight, 80.0, 88.0))
        assertTrue(far(MetricKind.weight, 80.0, 88.1))
        assertFalse(far(MetricKind.bodyTemperature, 36.5, 38.0))
        assertTrue(far(MetricKind.bodyTemperature, 36.5, 38.25))
        assertFalse(far(MetricKind.bodyFat, 22.0, 30.0))
        assertTrue(far(MetricKind.bodyFat, 22.0, 30.5))
    }

    @Test
    fun `no question without a threshold, a last value or a typed one`() {
        assertFalse(MeasureLastValueDeviation.deviates(MetricKind.glucose, 300.0, row(MetricKind.glucose, 90.0)))
        assertFalse(MeasureLastValueDeviation.deviates(MetricKind.weight, 8.0, null))
        assertFalse(MeasureLastValueDeviation.deviates(MetricKind.weight, null, row(MetricKind.weight, 80.0)))
        assertFalse(MeasureLastValueDeviation.deviates(MetricKind.pulse, 60.0, row(MetricKind.pulse, 0.0)))
        assertFalse(MeasureLastValueDeviation.deviates(Double.NaN, from = 80.0, threshold = Threshold.Relative(0.1)))
    }

    @Test
    fun `each half of a pressure is held against its own last half`() {
        val last = pressure(120.0, 80.0)
        assertTrue(MeasureLastValueDeviation.deviates(12.0, null, last))
        assertTrue(MeasureLastValueDeviation.deviates(125.0, 110.0, last))
        assertFalse(MeasureLastValueDeviation.deviates(150.0, 100.0, last))
        assertFalse(MeasureLastValueDeviation.deviates(null, null, last))
        assertFalse(MeasureLastValueDeviation.deviates(12.0, 8.0, null as Measurement?))
    }

    @Test
    fun `the last reading is the newest from any source, never one that only this phone has`() {
        val rows = listOf(
            row(MetricKind.weight, 71.0, id = "local-1"), row(MetricKind.pulse, 60.0), row(MetricKind.weight, 72.4, source = MeasurementSource.appleHealth, id = "scale"),
            row(MetricKind.weight, 73.0, id = "older"),
        )
        assertEquals("scale", MeasureLastValue.reading(MetricKind.weight, rows)?.id)
        assertNull(MeasureLastValue.reading(MetricKind.glucose, rows))
        assertNull(MeasureLastValue.reading(MetricKind.sleep, listOf(row(MetricKind.sleep, 7.5))))
    }

    // MARK: - The kinds of late

    @Test
    fun `the kinds logged by hand, the newest first, each once and three at most`() {
        val rows = listOf(
            row(MetricKind.weight, 72.0, at(9)), row(MetricKind.hrv, 40.0, at(8, 50), MeasurementSource.appleHealth), row(MetricKind.glucose, 95.0, at(8, 40)),
            row(MetricKind.weight, 72.0, at(8, 30)), row(MetricKind.vo2Max, 40.0, at(8, 20)), row(MetricKind.spo2, 97.0, at(8, 10)), row(MetricKind.pulse, 60.0, at(8)),
        )
        val offered = listOf(MetricKind.weight, MetricKind.glucose, MetricKind.spo2, MetricKind.pulse, MetricKind.hrv)
        assertEquals(listOf(MetricKind.weight, MetricKind.glucose, MetricKind.spo2), MeasureRecentEntryKinds.kinds(rows, offered))
    }

    @Test
    fun `a pulse taken with a pressure is the pressure, one alone stays a pulse`() {
        val rows = listOf(row(MetricKind.pulse, 64.0, at(7)), pressure(120.0, 80.0, at(7)), row(MetricKind.pulse, 70.0, at(6)))
        val both = listOf(MetricKind.bloodPressure, MetricKind.pulse)
        assertEquals(both, MeasureRecentEntryKinds.kinds(rows, both))
    }

    @Test
    fun `only the sixty newest count`() {
        val rows = (0 until 60).map { row(MetricKind.weight, 72.0, at(23).minusSeconds(it * 60L)) } + row(MetricKind.glucose, 90.0, at(1))
        assertEquals(listOf(MetricKind.weight), MeasureRecentEntryKinds.kinds(rows, listOf(MetricKind.weight, MetricKind.glucose)))
    }

    @Test
    fun `save and next goes to the latest other kind, or stays`() {
        val recent = listOf(MetricKind.weight, MetricKind.bloodPressure)
        assertEquals(MetricKind.bloodPressure, MeasureRecentEntryKinds.next(MetricKind.weight, recent))
        assertEquals(MetricKind.weight, MeasureRecentEntryKinds.next(MetricKind.glucose, recent))
        assertNull(MeasureRecentEntryKinds.next(MetricKind.weight, listOf(MetricKind.weight)))
    }

    // MARK: - The context of a glucose reading

    @Test
    fun `without a habit the hour decides, on the clock of the account`() {
        val calendar = Calendar(berlin)
        fun context(at: Instant, history: List<Measurement> = emptyList()) = GlucoseContextDefault.context(at, history, calendar)
        assertEquals(GlucoseContext.fasting, context(at(9, 59)))
        assertEquals(GlucoseContext.afterMeal, context(at(10)))
        assertEquals(GlucoseContext.afterMeal, context(at(21)))
        val history = listOf(
            row(MetricKind.glucose, 110.0, at(22, 30, day = 19), context = GlucoseContext.bedtime), row(MetricKind.glucose, 90.0, at(7, day = 18), context = GlucoseContext.random),
            row(MetricKind.glucose, 90.0, at(7, 10, day = 17), context = GlucoseContext.fasting),
        )
        assertEquals("the habit within ninety minutes wins", GlucoseContext.bedtime, context(at(21), history))
        assertEquals(GlucoseContext.afterMeal, context(at(20, 59), history))
        assertEquals("the newest first", GlucoseContext.random, context(at(8, 30), history))
        assertEquals("one without a context is no habit", GlucoseContext.afterMeal, context(at(21), listOf(row(MetricKind.glucose, 90.0, at(21, day = 19)))))
        assertEquals("the short way round midnight", 60, GlucoseContextDefault.clockDistance(at(23, 30), at(0, 30), calendar))
        assertEquals(91, GlucoseContextDefault.clockDistance(at(12), at(13, 31), calendar))
    }

    // MARK: - What a field opens with

    @Test
    fun `a correction opens in the unit and with the places of its row, never grouped`() {
        val standard = UnitPreferences.standard
        fun text(value: Double, kind: MetricKind, units: UnitPreferences = standard) = MeasureEditPrefill.text(value, kind, units, Locale.GERMANY)
        assertEquals("5,5", text(100.0, MetricKind.glucose, standard.copy(glucose = GlucoseUnit.mmolL)))
        assertEquals("100", text(100.0, MetricKind.glucose))
        assertEquals("159,6", text(72.4, MetricKind.weight, standard.copy(weight = WeightUnit.lb)))
        assertEquals("72,5", text(72.46, MetricKind.weight))
        assertEquals("1234,5", text(1234.5, MetricKind.vo2Max))
        assertEquals("120", MeasureEditPrefill.bloodPressureText(120.0, standard, Locale.GERMANY))
        assertEquals("16,0", MeasureEditPrefill.bloodPressureText(120.0, standard.copy(bloodPressure = BloodPressureUnit.kPa), Locale.GERMANY))
    }
}
