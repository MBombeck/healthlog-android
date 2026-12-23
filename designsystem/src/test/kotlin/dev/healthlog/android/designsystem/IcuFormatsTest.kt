package dev.healthlog.android.designsystem

import dev.healthlog.android.util.HLNumberFormat
import dev.healthlog.android.util.LocaleFormats
import java.io.File
import java.time.Instant
import java.time.ZoneId
import java.util.Locale
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class IcuFormatsTest {
    private val before = LocaleFormats.current

    @Before
    fun install() {
        LocaleFormats.current = IcuFormats
    }

    @After
    fun restore() {
        LocaleFormats.current = before
    }

    /** What the Swift code answered for the same number and language, see port/vectors. */
    @Test
    fun `numbers match iOS`() {
        val rows = Json.parseToJsonElement(File(System.getProperty("healthlog.vectors"), "foundation.json").readText())
            .jsonObject.getValue("numbers").jsonArray.map { it.jsonObject }
        check(rows.size > 1000)
        val differences = rows.mapNotNull { row ->
            fun text(key: String) = row.getValue(key).jsonPrimitive.content
            val (language, country) = text("locale").split('_')
            val locale = Locale.Builder().setLanguage(language).setRegion(country).build()
            val value = text("value").toDouble()
            val digits = text("digits").toInt()
            val actual = when (val function = text("function")) {
                "decimal" -> HLNumberFormat.decimal(value, digits, locale)
                "decimalMaximumFractionDigits" -> HLNumberFormat.decimalMaximumFractionDigits(value, digits, locale)
                "percent" -> HLNumberFormat.percent(value, digits, locale)
                "percentFraction" -> HLNumberFormat.percentFraction(value, locale)
                else -> error(function)
            }
            "${row["locale"]} ${row["function"]} $value: iOS ${text("text")}, here $actual".takeIf { actual != text("text") }
        }
        assertEquals(emptyList<String>(), differences)
    }

    @Test
    fun `the language orders the fields of a date`() {
        val instant = Instant.parse("2026-12-05T22:30:00Z")
        val berlin = ZoneId.of("Europe/Berlin")
        assertEquals("5. Dez.", IcuFormats.date(instant, "dMMM", Locale.GERMANY, berlin))
        assertEquals("Dec 5", IcuFormats.date(instant, "dMMM", Locale.US, berlin))
        assertEquals("12월 5일", IcuFormats.date(instant, "dMMM", Locale.KOREA, berlin))
        assertEquals("23:30", IcuFormats.date(instant, "jm", Locale.GERMANY, berlin))
    }
}
