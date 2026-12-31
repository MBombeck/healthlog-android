package dev.healthlog.android.designsystem

import dev.healthlog.android.models.UserProfile
import dev.healthlog.android.util.HLClock
import dev.healthlog.android.util.InMemoryUserDefaults
import dev.healthlog.android.util.LocaleFormats
import java.time.Instant
import java.time.ZoneId
import java.util.Locale
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The choice of the account turns the numbers, the language of the app writes the words. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class HLDateFormatTest {
    private val day = Instant.parse("2026-11-30T12:00:00Z")
    private val language = Locale.getDefault()

    @Before
    fun setUp() {
        LocaleFormats.current = IcuFormats
        HLClock.hold(day, ZoneId.of("Europe/Berlin"))
    }

    @After
    fun tearDown() {
        Locale.setDefault(language)
        HLClock.release()
    }

    private val chosen = HLDateFormat.entries - HLDateFormat.auto

    @Test
    fun `the numbers stand as chosen in every language`() {
        for (locale in listOf("de-DE", "en-US", "nl-NL", "es-ES", "ru-RU", "ko-KR", "zh-CN").map(Locale::forLanguageTag)) {
            Locale.setDefault(locale)
            assertEquals("$locale", listOf("30.11.2026", "30/11/2026", "11/30/2026", "2026-11-30"), chosen.map { it.formatDate(day, HLDateFormat.Style.numeric) })
        }
    }

    @Test
    fun `a month in words is written in the language of the app, whatever was chosen`() {
        for ((locale, text) in listOf(Locale.GERMANY to "30. November 2026", Locale.US to "November 30, 2026", Locale.UK to "30 November 2026", Locale.KOREA to "2026년 11월 30일")) {
            Locale.setDefault(locale)
            assertEquals("$locale", chosen.associateWith { text }, chosen.associateWith { it.formatDate(day, HLDateFormat.Style.long) })
        }
    }

    @Test
    fun `the slashes are offered by a server that takes them, or while they are the choice`() {
        val slashes = HLDateFormat.dayMonthYearSlashes
        assertEquals(HLDateFormat.entries - slashes, HLDateFormat.choices(HLDateFormat.dayMonthYear, featureKeys = null))
        assertEquals(HLDateFormat.entries, HLDateFormat.choices(HLDateFormat.dayMonthYear, featureKeys = "profile.date-format-slashes"))
        assertEquals(HLDateFormat.entries, HLDateFormat.choices(slashes, featureKeys = null))
    }

    @Test
    fun `the profile knows every format, and one nobody knows is written as the language has it`() {
        assertEquals(HLDateFormat.entries.map { it.rawValue }.toSet(), UserProfile.dateFormats)
        assertEquals(HLDateFormat.auto, HLDateFormat.current(InMemoryUserDefaults(mapOf(HLDateFormat.defaultsKey to "QUARTERS"))))
    }
}
