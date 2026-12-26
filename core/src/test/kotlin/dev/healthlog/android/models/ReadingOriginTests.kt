package dev.healthlog.android.models

import dev.healthlog.android.util.hlJson
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Where a relayed reading came from, read by the rules of the server. */
class ReadingOriginTests {
    private fun origin(source: MeasurementSource, version: String?, method: String? = null) = ReadingOrigin.of(source, version, method)
    private fun apple(version: String?) = origin(MeasurementSource.appleHealth, version)
    private fun connect(version: String?) = origin(MeasurementSource.healthConnect, version)

    @Test
    fun `an Apple product type is its family, a version number is none`() {
        val devices = listOf("Watch7,1", "iPhone15,2", "iPad13,4", "17.4", "Watch", "").map { apple(it)?.device }
        assertEquals(listOf("Apple Watch", "iPhone", "iPad", null, null, null), devices)
    }

    @Test
    fun `Health Connect names app and device, either side alone as well`() {
        assertEquals(ReadingOrigin("Samsung Health", "Galaxy Watch6"), connect("com.sec.android.app.shealth|Galaxy Watch6"))
        assertEquals(ReadingOrigin("Strava"), connect("com.strava|"))
        assertEquals(ReadingOrigin(device = "Pixel Watch 2"), connect("|Pixel Watch 2"))
        assertNull(connect("|"))
        assertNull(connect("no separator"))
    }

    @Test
    fun `a package is never shown, and no name is said twice`() {
        assertNull(connect("org.example.app|"))
        assertEquals(ReadingOrigin(device = "Scale 3"), connect("org.example.app|Scale 3"))
        assertNull(connect("com.google.android.apps.healthdata|"))
        assertEquals(ReadingOrigin(device = "Withings Body+"), connect("com.withings.wiscale2|Withings Body+"))
        assertNull(origin(MeasurementSource.manual, null, "MANUAL"))
    }

    @Test
    fun `a row of Apple Health with app and device reads like any other`() {
        assertEquals(ReadingOrigin("Withings", "Body+", HealthKitRecordingMethod.automatic), origin(MeasurementSource.appleHealth, "com.withings.wiScaleNG|Body+", "AUTOMATIC"))
        assertEquals("Apple Watch", apple("com.apple.health|Apple Inc. Watch")?.device)
        assertNull(apple("com.apple.health|Apple Inc. iPhone")?.app)
    }

    @Test
    fun `only the two relays carry app and device, the way of recording holds for all`() {
        assertNull(origin(MeasurementSource.withings, "com.strava|Watch"))
        assertEquals(HealthKitRecordingMethod.manual, origin(MeasurementSource.external, null, "MANUAL")?.method)
        assertNull(origin(MeasurementSource.healthConnect, null, "SOMETHING_NEW"))
    }

    private fun wire(fields: String = "", type: String = "WEIGHT", id: String = "m1") = hlJson.decodeFromString<MeasurementWireDTO>(
        """{"id":"$id","type":"$type","value":72.4,"measuredAt":"2026-12-03T06:10:00Z","source":"APPLE_HEALTH"$fields}""",
    )

    private val watch = ""","externalSourceVersion":"Watch7,1","recordingMethod":"AUTOMATIC","timeZone":"Asia/Kolkata""""

    @Test
    fun `both fields reach the reading, and an older server, null or another type cost nothing`() {
        assertEquals(ReadingOrigin(device = "Apple Watch", method = HealthKitRecordingMethod.automatic), wire(watch).toDomain().origin)
        for (fields in listOf("", ""","externalSourceVersion":null,"recordingMethod":null""", ""","externalSourceVersion":7,"recordingMethod":true""")) {
            assertEquals("m1", wire(fields).toDomain().id)
            assertNull(wire(fields).toDomain().origin)
        }
    }

    @Test
    fun `a stored reading keeps its origin, one stored before still loads`() {
        val reading = wire(watch).toDomain()
        val text = hlJson.encodeToString(Measurement.serializer(), reading)
        assertEquals(reading, hlJson.decodeFromString<Measurement>(text))
        val old = hlJson.encodeToString(Measurement.serializer(), reading.copy(origin = null))
        assertEquals(reading.copy(origin = null), hlJson.decodeFromString<Measurement>(old))
    }

    @Test
    fun `a blood pressure keeps what either half says`() {
        val merged = MeasurementAggregator.mergeBloodPressure(listOf(wire(type = "BLOOD_PRESSURE_SYS", id = "s"), wire(watch, "BLOOD_PRESSURE_DIA", "d"))).single()
        assertEquals("Apple Watch", merged.origin?.device)
        assertEquals("Asia/Kolkata", merged.timeZone)
        assertEquals("d", merged.bloodPressureDiastolicId)
    }
}
