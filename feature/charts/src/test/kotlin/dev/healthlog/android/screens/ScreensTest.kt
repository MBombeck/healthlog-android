package dev.healthlog.android.screens

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import dev.healthlog.android.designsystem.IcuFormats
import dev.healthlog.android.designsystem.ResourceCatalogue
import dev.healthlog.android.util.HLClock
import dev.healthlog.android.util.InMemoryUserDefaults
import dev.healthlog.android.util.LocaleFormats
import dev.healthlog.android.util.Localized
import dev.healthlog.android.util.ProfileTimeZoneBox
import java.time.Instant
import java.time.ZoneId
import java.util.Locale
import org.junit.After
import org.junit.Before
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** A German phone in the zone of the account, with the texts of the app. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "de-rDE")
abstract class ScreensTest(private val now: Instant = Instant.parse("2026-11-30T09:41:00Z")) {
    private val locale = Locale.getDefault()
    private val formats = LocaleFormats.current
    private val catalogue = Localized.catalogue
    private val zoneBox = ProfileTimeZoneBox.shared

    @Before
    fun german() {
        Locale.setDefault(Locale.GERMANY)
        LocaleFormats.current = IcuFormats
        Localized.catalogue = ResourceCatalogue { ApplicationProvider.getApplicationContext<Application>().resources }
        clocks(account = berlin, phone = berlin)
    }

    @After
    fun back() {
        Locale.setDefault(locale)
        LocaleFormats.current = formats
        Localized.catalogue = catalogue
        ProfileTimeZoneBox.shared = zoneBox
        HLClock.release()
    }

    protected fun clocks(account: ZoneId, phone: ZoneId) {
        HLClock.hold(now, phone)
        ProfileTimeZoneBox.shared = ProfileTimeZoneBox(InMemoryUserDefaults()).apply { update(account) }
    }

    protected companion object {
        val berlin: ZoneId = ZoneId.of("Europe/Berlin")
    }
}
