package dev.healthlog.android.designsystem

import dev.healthlog.android.util.LocaleDecimalParser
import dev.healthlog.android.util.LocaleFormats
import java.util.Locale
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Transferred from HealthLogTests/Util/LocaleDecimalParserTests.swift. Here because ICU reads the numbers. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class LocaleDecimalParserTests {
    private val before = LocaleFormats.current

    @Before
    fun install() {
        LocaleFormats.current = IcuFormats
    }

    @After
    fun restore() {
        LocaleFormats.current = before
    }

    private fun reads(text: String, locale: Locale, value: Double) = assertEquals("$text in $locale", value, LocaleDecimalParser.parse(text, locale) ?: Double.NaN, 0.0)

    @Test
    fun theWayTheLanguageWritesIt() {
        reads("5,5", Locale.GERMANY, 5.5)
        reads("72,4", Locale.GERMANY, 72.4)
        reads("1.234,5", Locale.GERMANY, 1234.5)
        reads("72.4", Locale.US, 72.4)
        reads("80", Locale.GERMANY, 80.0)
        reads("80", Locale.US, 80.0)
    }

    @Test
    fun aPointIsReadInGermanToo() = reads("72.4", Locale.GERMANY, 72.4)

    /** Seen, and not taken for zero. */
    @Test
    fun noNumber() {
        for (text in listOf("", "   ", "abc")) assertNull(text, LocaleDecimalParser.parse(text, Locale.GERMANY))
        assertNull(LocaleDecimalParser.parse("1.000.000", Locale.US))
    }
}
