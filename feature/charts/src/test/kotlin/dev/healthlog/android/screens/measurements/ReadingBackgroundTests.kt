package dev.healthlog.android.screens.measurements

import dev.healthlog.android.designsystem.ReadingBackground
import dev.healthlog.android.models.Measurement
import dev.healthlog.android.models.MeasurementSource
import dev.healthlog.android.models.MeasurementValue
import dev.healthlog.android.models.MetricKind
import dev.healthlog.android.models.ReadingOrigin
import dev.healthlog.android.screens.ScreensTest
import dev.healthlog.android.util.localized
import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The one wording every list and page shows on a tap. */
class ReadingBackgroundTests : ScreensTest() {
    private fun reading(source: MeasurementSource, version: String? = null, method: String? = null, id: String = "m1") =
        Measurement(id, MetricKind.weight, Instant.EPOCH, MeasurementValue.Scalar(72.0), source = source, origin = ReadingOrigin.of(source, version, method))

    @Test
    fun `app, device and way of recording stand in one line, the source only where it is not shown`() {
        val watch = reading(MeasurementSource.healthConnect, "com.sec.android.app.shealth|Galaxy Watch6", "AUTOMATIC")
        val method = localized("measurement.recording.automatic")
        assertTrue("it is translated", !method.startsWith("measurement."))
        assertEquals("Samsung Health, Galaxy Watch6, $method", ReadingBackground.originLine(watch, namesSource = false))
        assertEquals("Health Connect, Samsung Health, Galaxy Watch6, $method", ReadingBackground.originLine(watch, namesSource = true))
    }

    @Test
    fun `a phrase alone starts its line, a product keeps its spelling`() {
        val alone = ReadingBackground.originLine(reading(MeasurementSource.external, null, "MANUAL"), namesSource = false)!!
        assertTrue(alone, alone.first().isUpperCase())
        assertEquals("iPhone", ReadingBackground.originLine(reading(MeasurementSource.appleHealth, "iPhone15,2"), namesSource = false))
    }

    @Test
    fun `nothing more to say is no note, a locked reading has its reason`() {
        assertNull(ReadingBackground.of(reading(MeasurementSource.withings), namesSource = false, explainsLock = true))
        assertEquals("Withings", ReadingBackground.of(reading(MeasurementSource.withings), namesSource = true, explainsLock = false)?.origin)
        val locked = ReadingBackground.of(reading(MeasurementSource.garmin), namesSource = false, explainsLock = true)!!
        assertNull(locked.origin)
        assertEquals(localized("measurement.readOnly.explain"), locked.lock)
        val night = ReadingBackground.of(reading(MeasurementSource.appleHealth, "Watch7,1", id = "sleep:2026-12-03"), namesSource = false, explainsLock = true)!!
        assertEquals(localized("measurement.readOnly.aggregate"), night.lock)
        assertTrue(night.spoken, night.spoken.startsWith("Apple Watch. "))
    }

    @Test
    fun `TalkBack hears closed, or open and the lines themselves`() {
        val watch = ReadingBackground.of(reading(MeasurementSource.healthConnect, "com.strava|Watch 2"), namesSource = false, explainsLock = true)!!
        assertEquals(localized("Collapsed"), watch.spokenState(isOpen = false))
        val open = watch.spokenState(isOpen = true)
        assertTrue(open, open.startsWith(localized("Expanded")) && "Strava, Watch 2" in open && open.endsWith(localized("measurement.readOnly.explain")))
    }
}
