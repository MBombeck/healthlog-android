package dev.healthlog.android.screens

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import dev.healthlog.android.designsystem.IcuFormats
import dev.healthlog.android.designsystem.ResourceCatalogue
import dev.healthlog.android.util.HLClock
import dev.healthlog.android.util.LocaleFormats
import dev.healthlog.android.util.Localized
import java.time.Instant
import java.time.ZoneId
import java.util.Locale
import java.util.TimeZone
import org.junit.After
import org.junit.Before
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The texts and dates of the app, in English, on a morning in Berlin. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
abstract class WellbeingTest {
    private val locale = Locale.getDefault()
    private val zone = TimeZone.getDefault()
    private val formats = LocaleFormats.current
    private val catalogue = Localized.catalogue

    @Before
    fun speakAsTheAppDoes() {
        val berlin = ZoneId.of("Europe/Berlin")
        Locale.setDefault(Locale.US)
        TimeZone.setDefault(TimeZone.getTimeZone(berlin))
        HLClock.hold(Instant.parse("2026-11-30T09:41:00Z"), berlin)
        LocaleFormats.current = IcuFormats
        Localized.catalogue = ResourceCatalogue { ApplicationProvider.getApplicationContext<Application>().resources }
    }

    @After
    fun restore() {
        Localized.catalogue = catalogue
        LocaleFormats.current = formats
        HLClock.release()
        TimeZone.setDefault(zone)
        Locale.setDefault(locale)
    }
}
