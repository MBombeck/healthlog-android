package dev.healthlog.android.screens.measure

import dev.healthlog.android.models.BloodPressureUnit
import dev.healthlog.android.models.GlucoseUnit
import dev.healthlog.android.models.MeasurementRanges.BloodPressureComponent
import dev.healthlog.android.models.MeasurementRanges.ValidationOutcome
import dev.healthlog.android.models.MetricKind
import dev.healthlog.android.models.UnitPreferences
import dev.healthlog.android.models.WeightUnit
import dev.healthlog.android.screens.ScreensTest
import dev.healthlog.android.util.localized
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** What is typed in the unit of the account is stored in the unit of the server. */
class MeasureEntryConversionTests : ScreensTest() {
    private val standard = UnitPreferences.standard
    private val pounds = standard.copy(weight = WeightUnit.lb)
    private val mmol = standard.copy(glucose = GlucoseUnit.mmolL)
    private val kPa = standard.copy(bloodPressure = BloodPressureUnit.kPa)
    private val all = pounds.copy(glucose = GlucoseUnit.mmolL, bloodPressure = BloodPressureUnit.kPa)

    private fun canonical(value: Double, kind: MetricKind, units: UnitPreferences) = MeasureEntryConversion.canonicalScalar(value, kind, units)
    private fun check(raw: String, kind: MetricKind, units: UnitPreferences = standard) = MeasureEntryValidation.validateScalar(raw, kind, units)

    @Test
    fun `the number is converted, not taken as it is`() {
        assertEquals(69.853, canonical(154.0, MetricKind.weight, pounds), 0.01)
        assertEquals(69.853, canonical(154.0, MetricKind.bodyWater, pounds), 0.01)
        assertEquals(4.9895, canonical(11.0, MetricKind.boneMass, pounds), 0.01)
        assertEquals(99.10, canonical(5.5, MetricKind.glucose, mmol), 0.05)
        assertEquals(120.01, kPa.canonicalBloodPressure(fromDisplayed = 16.0), 0.05)
        assertEquals(ValidationOutcome.ok, check("5,5", MetricKind.glucose, mmol))
        assertEquals(ValidationOutcome.ok, MeasureEntryValidation.validateBloodPressure("16,0", BloodPressureComponent.systolic, kPa))
    }

    @Test
    fun `there and back is the same number`() {
        for ((kind, stored, units) in listOf(
            Triple(MetricKind.weight, 72.4, pounds), Triple(MetricKind.weight, 103.7, pounds), Triple(MetricKind.glucose, 97.3, mmol),
            Triple(MetricKind.glucose, 180.0, mmol), Triple(MetricKind.bodyWater, 42.0, pounds), Triple(MetricKind.boneMass, 3.2, pounds),
        )) {
            assertEquals(kind.rawValue, stored, canonical(MeasureEntryConversion.displayScalar(stored, kind, units), kind, units), 0.0001)
        }
        for (stored in listOf(80.0, 90.0, 120.0, 145.0)) assertEquals(stored, kPa.canonicalBloodPressure(fromDisplayed = kPa.convertBloodPressure(stored)), 0.0001)
    }

    @Test
    fun `the units of the server and kinds with one unit pass untouched`() {
        assertEquals(72.4, canonical(72.4, MetricKind.weight, standard), 0.0)
        assertEquals(92.0, canonical(92.0, MetricKind.glucose, standard), 0.0)
        assertEquals(120.0, standard.canonicalBloodPressure(fromDisplayed = 120.0), 0.0)
        assertEquals(62.0, canonical(62.0, MetricKind.pulse, all), 0.0)
        assertEquals(62.0, MeasureEntryConversion.displayScalar(62.0, MetricKind.pulse, all), 0.0)
    }

    @Test
    fun `a value is judged in the unit it is stored in`() {
        assertEquals(ValidationOutcome.belowMinimum, check("-500", MetricKind.weight))
        assertEquals(ValidationOutcome.aboveMaximum, check("99999", MetricKind.glucose))
        assertEquals(ValidationOutcome.aboveMaximum, check("5000", MetricKind.weight, pounds))
        assertEquals(ValidationOutcome.ok, check("160", MetricKind.weight, pounds))
        assertEquals(ValidationOutcome.notANumber, check("abc", MetricKind.weight))
        assertEquals(ValidationOutcome.empty, check(" ", MetricKind.weight))
        assertEquals(ValidationOutcome.aboveMaximum, MeasureEntryValidation.validateBloodPressure("1234", BloodPressureComponent.systolic, standard))
    }

    @Test
    fun `the hint names the range in the unit that is typed`() {
        fun hint(kind: MetricKind, units: UnitPreferences, outcome: ValidationOutcome = ValidationOutcome.aboveMaximum) =
            MeasureEntryValidation.localizedError(outcome, kind, units = units)
        val glucose = hint(MetricKind.glucose, mmol).orEmpty()
        assertTrue(glucose, "mmol/L" in glucose && "mg/dL" !in glucose)
        assertTrue("lb" in hint(MetricKind.weight, pounds).orEmpty())
        assertTrue("kg" in hint(MetricKind.weight, standard).orEmpty())
        assertNull(hint(MetricKind.weight, standard, ValidationOutcome.empty))
        assertEquals(localized("Please enter a number."), hint(MetricKind.weight, standard, ValidationOutcome.notANumber))
        assertEquals("lb", MeasureEntryConversion.entrySuffix(MetricKind.weight, pounds))
    }

    @Test
    fun `the upper value stands above the lower one`() {
        assertFalse(MeasureEntryValidation.bloodPressureOrderIsValid("80", "120"))
        assertFalse(MeasureEntryValidation.bloodPressureOrderIsValid("120", "120"))
        assertNotNull(MeasureEntryValidation.bloodPressureOrderError("80", "120"))
        assertNull(MeasureEntryValidation.bloodPressureOrderError("120", "80"))
        assertNull("nothing to say while one is missing", MeasureEntryValidation.bloodPressureOrderError("80", ""))
        assertEquals(MeasureEntryValidation.BloodPressurePlaceholders("120", "80"), MeasureEntryValidation.bloodPressurePlaceholders(standard))
        assertEquals("16", MeasureEntryValidation.bloodPressurePlaceholders(kPa).systolic)
    }
}
