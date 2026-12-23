package dev.healthlog.android.designsystem

import android.content.Context
import android.provider.Settings
import androidx.test.core.app.ApplicationProvider
import dev.healthlog.android.util.DeviceLocale
import dev.healthlog.android.util.HLClock
import dev.healthlog.android.util.LocaleFormats
import java.time.Instant
import java.time.ZoneId
import java.util.Locale
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The switch of the phone reaches every clock, unless the account says otherwise. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class DeviceClockTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val evening = Instant.parse("2026-11-30T19:05:00Z")
    private val language = Locale.getDefault()

    @Before
    fun setUp() {
        LocaleFormats.current = IcuFormats
        HLClock.hold(evening, ZoneId.of("Europe/Berlin"))
    }

    @After
    fun tearDown() {
        DeviceLocale.uses24HourClock = null
        Locale.setDefault(language)
        HLClock.release()
    }

    private fun set(locale: Locale, switch: String?): List<String> {
        Locale.setDefault(locale)
        Settings.System.putString(context.contentResolver, Settings.System.TIME_12_24, switch)
        DeviceLocale.uses24HourClock = context.hourSwitch()
        return listOf(
            HLTimeFormat.auto.formatTime(evening), HLDateFormat.auto.formatDateTime(evening),
            LocaleFormats.current.date(evening, "EEEEMMMdjm", DeviceLocale.current, HLClock.zone()), HLTimeFormat.twelveHour.formatTime(evening),
        ).map { it.replace('\u202f', ' ') }
    }

    @Test
    fun `an English phone set to 24 hours writes 20 hours`() =
        assertEquals(listOf("20:05", "Nov 30, 2026 at 20:05", "Monday, Nov 30 at 20:05", "8:05 PM"), set(Locale.US, "24"))

    @Test
    fun `a German phone set to 12 hours writes 8 PM`() = assertEquals("8:05 PM", set(Locale.GERMANY, "12").first())

    @Test
    fun `a switch that says what the language does anyway changes nothing`() {
        assertEquals(set(Locale.US, null), set(Locale.US, "12"))
        assertNull(DeviceLocale.uses24HourClock)
        assertEquals(set(Locale.GERMANY, null), set(Locale.GERMANY, "24"))
        assertNull(DeviceLocale.uses24HourClock)
    }
}
