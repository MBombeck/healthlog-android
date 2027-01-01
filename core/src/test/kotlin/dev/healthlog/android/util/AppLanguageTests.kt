package dev.healthlog.android.util

import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AppLanguageTests {
    @Test
    fun `a tag names a language the app ships, or English`() {
        val expected = mapOf(
            "de" to AppLanguage.de, "de_AT" to AppLanguage.de, "en-US" to AppLanguage.en, "nl-BE" to AppLanguage.nl, "ko-KR" to AppLanguage.ko,
            "es-419" to AppLanguage.es, "ru-RU" to AppLanguage.ru, "ru" to AppLanguage.ru, "fr-FR" to AppLanguage.en, "" to AppLanguage.en,
        )
        assertEquals(expected, expected.mapValues { AppLanguage.resolve(it.key) })
        assertEquals(AppLanguage.en, AppLanguage.resolve(null as String?))
    }

    @Test
    fun `Chinese folds by script, then by region`() {
        for (tag in listOf("zh", "zh-Hans", "zh_Hans_CN", "zh-CN", "zh-SG", "zh-Hans-HK")) assertEquals(tag, AppLanguage.zhHans, AppLanguage.resolve(tag))
        for (tag in listOf("zh-Hant", "zh-TW", "zh-HK", "zh-MO", "zh-Hant-CN")) {
            assertEquals(tag, AppLanguage.en, AppLanguage.resolve(tag))
            assertNull(tag, AppLanguage.chosen(preferredLanguage = tag))
        }
    }

    @Test
    fun `the server has its own name for Chinese`() {
        assertEquals("zh-CN", AppLanguage.zhHans.serverCode)
        assertEquals("zh-Hans-CN", AppLanguage.zhHans.regionTag(region = "cn"))
        for (language in AppLanguage.entries - AppLanguage.zhHans) assertEquals(language.rawValue, language.serverCode)
    }

    @Test
    fun `a request names the region first and the plain language behind it`() {
        assertEquals("en-US, en;q=0.9", AppLanguage.en.acceptLanguageHeader(region = "US"))
        assertEquals("zh-Hans-DE, zh-Hans;q=0.9", AppLanguage.zhHans.acceptLanguageHeader(region = "de"))
        assertEquals("a phone that names no country", "de", AppLanguage.de.acceptLanguageHeader(region = null))
    }

    @Test
    fun `Chinese formats at home, whatever the region`() {
        assertEquals(Locale.forLanguageTag("zh-CN"), AppLanguage.zhHans.formattingLocale(region = "DE"))
        assertEquals(Locale.forLanguageTag("zh-CN"), AppLanguage.zhHans.formattingLocale(region = null))
        assertEquals(Locale.forLanguageTag("ru-RU"), AppLanguage.ru.formattingLocale(region = "DE"))
    }

    @Test
    fun `Chinese names the month in front of the day`() {
        assertEquals("MMMd", AppLanguage.zhHans.shortDayMonthTemplate)
        assertEquals("dMMM", AppLanguage.ru.shortDayMonthTemplate)
    }
}

class ReachabilityVerdictTests {
    private val invalidates = dev.healthlog.android.services.Reachability

    @Test
    fun `the first word of the monitor and a repeated one keep the verdict, a change ends it`() {
        assertEquals(false, invalidates.invalidatesVerdict(previous = null, next = "wifi"))
        assertEquals(false, invalidates.invalidatesVerdict(previous = "wifi", next = "wifi"))
        assertTrue(invalidates.invalidatesVerdict(previous = "wifi", next = "cellular"))
    }
}
