package dev.healthlog.android.screens.measurements

import dev.healthlog.android.models.GlucoseContext
import dev.healthlog.android.models.GlucoseUnit
import dev.healthlog.android.models.Measurement
import dev.healthlog.android.models.MeasurementValue
import dev.healthlog.android.models.MetricKind
import dev.healthlog.android.models.UnitPreferences
import dev.healthlog.android.models.WeightUnit
import dev.healthlog.android.screens.MeasurementsWorld
import dev.healthlog.android.screens.ScreensTest
import dev.healthlog.android.util.HLError
import java.time.Instant
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The sheet that corrects a reading: what is typed is converted, what nobody touched stays the stored number. */
class EditMeasurementUnitConversionTests : ScreensTest() {
    private val at = Instant.parse("2026-11-20T07:12:34Z")
    private val pounds = UnitPreferences.standard.copy(weight = WeightUnit.lb, glucose = GlucoseUnit.mmolL)

    private fun weight(value: Double = 72.4567, id: String = "w5") = Measurement(id, MetricKind.weight, at, MeasurementValue.Scalar(value), note = "vorher")
    private fun pressure() = Measurement("sys-3", MetricKind.bloodPressure, at, MeasurementValue.BloodPressure(121.4, 78.6), bloodPressureDiastolicId = "dia-3")
    private fun state(measurement: Measurement, units: UnitPreferences = UnitPreferences.standard) = EditMeasurementSheetState(measurement, units)

    @Test
    fun `a note alone leaves the number as it is stored, in every unit`() {
        for (units in listOf(UnitPreferences.standard, pounds)) {
            val state = state(weight(), units)
            assertFalse(state.isDirty)
            state.note = "nachher"
            assertTrue(state.isDirty)
            assertEquals(MeasurementValue.Scalar(72.4567), state.newValue())
        }
        val pressure = state(pressure()).apply { diastolicText = "80" }
        assertEquals("the upper half was not touched", MeasurementValue.BloodPressure(121.4, 80.0), pressure.newValue())
    }

    @Test
    fun `a number outside the range that is stored may stay, one that is typed may not`() {
        val state = state(weight(value = 900.0))
        assertTrue(state.isValid)
        state.scalarText = "901"
        assertFalse(state.isValid)
        assertNull(state.newValue())
    }

    @Test
    fun `what is typed is converted into the unit of the server`() {
        val state = state(weight(), pounds).apply { scalarText = "154" }
        assertEquals(69.853, (state.newValue() as MeasurementValue.Scalar).value, 0.01)
        val glucose = Measurement("g1", MetricKind.glucose, at, MeasurementValue.Scalar(97.0), glucoseContext = GlucoseContext.fasting)
        assertEquals(99.1, (state(glucose, pounds).apply { scalarText = "5,5" }.newValue() as MeasurementValue.Scalar).value, 0.05)
    }

    @Test
    fun `the upper value of a pressure stays above the lower one`() {
        val state = state(pressure()).apply { systolicText = "70" }
        assertFalse(state.isValid)
        state.systolicText = "125"
        assertTrue(state.isValid)
    }

    @Test
    fun `a pressure is corrected in both its rows, and keeps the id of the lower one`() = runBlocking {
        val world = MeasurementsWorld()
        val state = state(pressure()).apply { systolicText = "125" }
        var saved: Measurement? = null
        var settled = 0
        assertTrue(state.save(world.container.measurementsRepo, { settled += 1 }) { saved = it })
        assertEquals(listOf("PUT measurements/sys-3", "PUT measurements/dia-3"), world.writes.map { it.substringBefore(" {") })
        assertTrue(world.writes.toString(), "\"value\":125" in world.writes[0] && "\"value\":78.6" in world.writes[1])
        assertEquals("dia-3", saved?.bloodPressureDiastolicId)
        assertEquals(1, settled)
    }

    @Test
    fun `without a connection the edit is kept and shown, and the sheet closes`() = runBlocking {
        val world = MeasurementsWorld(MeasurementsWorld.State.offline)
        val state = state(weight()).apply { scalarText = "70,1"; note = "" }
        var saved: Measurement? = null
        var settled = 0
        assertTrue(state.save(world.container.measurementsRepo, { settled += 1 }) { saved = it })
        assertEquals(MeasurementValue.Scalar(70.1), saved?.value)
        assertNull("an emptied note is gone", saved?.note)
        assertEquals("nothing is settled while it waits", 0, settled)
        assertNull(state.error)
    }

    @Test
    fun `a refused edit keeps the sheet open with what is typed`() = runBlocking {
        val world = MeasurementsWorld().apply { writeStatus = 422 }
        val state = state(weight()).apply { scalarText = "70,1" }
        assertFalse(state.save(world.container.measurementsRepo) { error("nothing was saved") })
        assertTrue(state.error is HLError.Server)
        assertEquals("70,1", state.scalarText)
    }

    @Test
    fun `nothing is measured in the future, but a row that says so keeps its time`() {
        val later = Instant.parse("2027-01-01T08:00:00Z")
        assertEquals(Instant.parse("2026-11-30T09:41:00Z"), state(weight()).recordedAtBound)
        assertEquals(later, state(weight().copy(recordedAt = later)).recordedAtBound)
    }
}
