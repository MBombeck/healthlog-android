package dev.healthlog.android.testing

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import dev.healthlog.android.designsystem.IcuFormats
import dev.healthlog.android.designsystem.ResourceCatalogue
import dev.healthlog.android.util.HLClock
import dev.healthlog.android.util.InMemoryUserDefaults
import dev.healthlog.android.util.LocaleFormats
import dev.healthlog.android.util.Localized
import dev.healthlog.android.util.UserDefaults
import java.time.Instant
import java.time.ZoneId
import java.util.Locale
import java.util.TimeZone
import org.junit.rules.TestWatcher
import org.junit.runner.Description

/** Speaks and tells the time as the app does: English texts from the resources, Monday, 30 November 2026, 10:41 in Berlin. */
class AppWords(private val now: Instant = Instant.parse("2026-11-30T09:41:00Z")) : TestWatcher() {
    private val zone = TimeZone.getDefault()
    private val locale = Locale.getDefault()
    private val formats = LocaleFormats.current
    private val catalogue = Localized.catalogue

    override fun starting(description: Description) {
        val berlin = ZoneId.of("Europe/Berlin")
        Locale.setDefault(Locale.US)
        TimeZone.setDefault(TimeZone.getTimeZone(berlin))
        HLClock.hold(now, berlin)
        UserDefaults.standard = InMemoryUserDefaults()
        LocaleFormats.current = IcuFormats
        Localized.catalogue = ResourceCatalogue { ApplicationProvider.getApplicationContext<Application>().resources }
    }

    override fun finished(description: Description) {
        HLClock.release()
        Locale.setDefault(locale)
        TimeZone.setDefault(zone)
        LocaleFormats.current = formats
        Localized.catalogue = catalogue
    }
}
