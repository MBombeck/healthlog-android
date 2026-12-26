package dev.healthlog.android.screens.measure

import dev.healthlog.android.models.GlucoseContext
import dev.healthlog.android.models.MetricKind
import dev.healthlog.android.models.ServerFeatureKey
import dev.healthlog.android.models.toCreateDTOs
import dev.healthlog.android.models.Measurement
import dev.healthlog.android.models.MeasurementValue
import dev.healthlog.android.screens.MeasurementsWorld
import dev.healthlog.android.screens.ScreensTest
import dev.healthlog.android.stores.measurementsStore
import dev.healthlog.android.util.HLError
import java.time.Instant
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The form that logs: what it opens with, what it saves, and where it goes next. */
class MeasureSheetStateTest : ScreensTest() {
    private fun MeasurementsWorld.sheet(kind: MetricKind? = null) = MeasureSheetState(container, kind)

    @Test
    fun `every kind on offer can be sent, each once`() {
        val kinds = MeasureSheetView.supportedKinds
        assertEquals(kinds.toSet().size, kinds.size)
        for (kind in kinds) {
            val value = if (kind == MetricKind.bloodPressure) MeasurementValue.BloodPressure(120.0, 80.0) else MeasurementValue.Scalar(5.0)
            assertTrue(kind.rawValue, Measurement("a", kind, Instant.EPOCH, value).toCreateDTOs().isNotEmpty())
            assertTrue(kind.rawValue, MeasureSheetView.placeholder(kind, dev.healthlog.android.models.UnitPreferences.standard).isNotEmpty())
        }
    }

    @Test
    fun `it opens on the kind asked for, else on the one saved last, else on the blood pressure`() = runBlocking {
        val world = MeasurementsWorld()
        assertEquals(MetricKind.bloodPressure, world.sheet().kind)
        assertEquals("nobody logs a night by hand", MetricKind.bloodPressure, world.sheet(MetricKind.sleep).kind)
        world.sheet(MetricKind.weight).apply { scalar = "72,4" }.save(reduceMotion = true)
        assertEquals(MetricKind.weight, world.sheet().kind)
        assertEquals(MetricKind.glucose, world.sheet(MetricKind.glucose).kind)
    }

    @Test
    fun `a saved reading is sent once and its deletion takes the way back`() = runBlocking {
        val world = MeasurementsWorld()
        val sheet = world.sheet(MetricKind.weight).apply { scalar = "72,4"; note = "" }
        assertTrue(sheet.isDirty && sheet.canSave)
        assertTrue("it closes", sheet.save(reduceMotion = true))
        assertTrue(world.writes.single(), "\"value\":72.4" in world.writes.single() && "WEIGHT" in world.writes.single())
        assertNotNull(world.container.undoCoordinator.current)
        world.container.undoCoordinator.performUndo()
        assertTrue(world.writes.last(), world.writes.last().startsWith("DELETE measurements/new-1"))
        assertTrue(world.container.measurementsStore.recent.isEmpty())
    }

    @Test
    fun `a reading that waits for a connection is saved, and the form does not ask for it again`() = runBlocking {
        val world = MeasurementsWorld(MeasurementsWorld.State.offline)
        assertTrue(world.sheet(MetricKind.weight).apply { scalar = "72,4" }.save(reduceMotion = true))
        assertEquals(1, world.container.measurementsStore.recent.size)
    }

    @Test
    fun `a refused reading keeps the form with its error, and trying again saves it`() = runBlocking {
        val world = MeasurementsWorld().apply { writeStatus = 422 }
        val sheet = world.sheet(MetricKind.weight).apply { scalar = "72,4" }
        assertFalse(sheet.save(reduceMotion = true))
        assertTrue(sheet.saveError is HLError.Server)
        assertEquals("72,4", sheet.scalar)
        world.writeStatus = 200
        assertTrue(sheet.saveAgain(reduceMotion = true))
        assertEquals(1, world.container.measurementsStore.recent.size)
    }

    @Test
    fun `save and next empties the fields, keeps the time and goes to the other kind`() = runBlocking {
        val world = MeasurementsWorld()
        world.sheet(MetricKind.pulse).apply { scalar = "61" }.save(reduceMotion = true)
        val time = Instant.parse("2026-11-29T18:00:00Z")
        val sheet = world.sheet(MetricKind.weight).apply { scalar = "72,4"; note = "x"; recordedAt = time }
        sheet.save(goOn = true, reduceMotion = true)
        assertEquals(MetricKind.pulse, sheet.kind)
        assertEquals("", sheet.scalar + sheet.note)
        assertEquals(time, sheet.recordedAt)
        assertFalse(sheet.isSaved)
    }

    @Test
    fun `the context of a glucose reading follows its time until one is picked`() {
        val sheet = MeasurementsWorld().sheet(MetricKind.glucose)
        sheet.recordedAt = Instant.parse("2026-11-30T06:00:00Z")
        assertEquals(GlucoseContext.fasting, sheet.glucoseContext)
        sheet.recordedAt = Instant.parse("2026-11-30T12:00:00Z")
        assertEquals(GlucoseContext.afterMeal, sheet.glucoseContext)
        sheet.pickedGlucoseContext = GlucoseContext.bedtime
        assertEquals(GlucoseContext.bedtime, sheet.glucoseContext)
    }

    @Test
    fun `the usual context goes by the zone the form opened in`() {
        val sheet = MeasurementsWorld().sheet(MetricKind.glucose)
        sheet.recordedAt = Instant.parse("2026-11-30T12:00:00Z")
        clocks(account = java.time.ZoneId.of("America/New_York"), phone = berlin)
        assertEquals("13:00 in Berlin, not 07:00 in New York", GlucoseContext.afterMeal, sheet.glucoseContext)
    }

    // MARK: - The second reading of the week

    private fun week(status: String, step: String?) = """{"week":{"id":"w1","status":"$status","plannedDays":7,"dayIndexToday":2,"timeZone":"Europe/Berlin","days":[],
        "progress":{"countedReadings":4,"plannedReadings":24},
        "summary":{"overall":{},"morning":{},"evening":{},"minReadings":12,"reference":null},
        "nextStep":${step?.let { """{"kind":"second_reading","slot":"morning","after":"2026-11-30T09:42:00Z","until":"2026-11-30T10:11:00Z"}""" }}}}"""

    private fun bloodPressure(features: String?, answer: String): Pair<MeasurementsWorld, MeasureSheetState> {
        val world = MeasurementsWorld(features = features).apply { week = answer }
        return world to world.sheet(MetricKind.bloodPressure).apply { systolic = "121"; diastolic = "79" }
    }

    @Test
    fun `the running week keeps the form open for the second reading, at a time of its own`() = runBlocking {
        val (world, sheet) = bloodPressure(ServerFeatureKey.bloodPressureWeek.rawValue, week("active", "second"))
        sheet.lookForRunningWeek()
        assertFalse(sheet.save(reduceMotion = true))
        assertNotNull(sheet.secondReading)
        assertEquals("", sheet.systolic + sheet.diastolic)
        assertEquals(2, world.writes.size)
    }

    @Test
    fun `without the feature, a week or a step the form closes`() = runBlocking {
        for ((features, answer) in listOf(
            null to week("active", "second"), ServerFeatureKey.bloodPressureWeek.rawValue to """{"week":null}""", ServerFeatureKey.bloodPressureWeek.rawValue to week("active", null),
        )) {
            val (_, sheet) = bloodPressure(features, answer)
            sheet.lookForRunningWeek()
            assertTrue("$features", sheet.save(reduceMotion = true))
            assertNull(sheet.secondReading)
        }
    }
}
