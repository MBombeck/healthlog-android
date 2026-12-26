package dev.healthlog.android.screens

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
import org.junit.After
import org.junit.Before
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** A test of rules that speak: the catalogue in one language, Berlin, Monday, 30 November 2026, 10:41. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
abstract class RuleTest(private val language: Locale = Locale.US) {
    protected val now: Instant = Instant.parse("2026-11-30T09:41:00Z")
    protected val berlin: ZoneId = ZoneId.of("Europe/Berlin")
    private val formats = LocaleFormats.current
    private val catalogue = Localized.catalogue
    private val zone = TimeZone.getDefault()
    private val defaults = UserDefaults.standard

    @Before
    fun speakAsTheAppDoes() {
        Locale.setDefault(language)
        RuntimeEnvironment.setQualifiers("+${language.language}-r${language.country}")
        TimeZone.setDefault(TimeZone.getTimeZone(berlin))
        HLClock.hold(now, berlin)
        LocaleFormats.current = IcuFormats
        Localized.catalogue = ResourceCatalogue { ApplicationProvider.getApplicationContext<Application>().resources }
        UserDefaults.standard = InMemoryUserDefaults()
    }

    @After
    fun restore() {
        HLClock.release()
        LocaleFormats.current = formats
        Localized.catalogue = catalogue
        TimeZone.setDefault(zone)
        UserDefaults.standard = defaults
    }
}
