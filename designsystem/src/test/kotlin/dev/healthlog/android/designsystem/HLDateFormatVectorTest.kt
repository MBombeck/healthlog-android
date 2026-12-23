package dev.healthlog.android.designsystem

import java.io.File
import java.time.Instant
import java.time.ZoneId
import java.util.Locale
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Dates as Foundation writes them, in every language the app speaks (port/vectors/dates.swift). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class HLDateFormatVectorTest {
    @Test
    fun `dates match iOS`() {
        val rows = Json.parseToJsonElement(File(System.getProperty("healthlog.vectors"), "dates.json").readText()).jsonArray.map { it.jsonObject }
        check(rows.size > 150)
        val differences = rows.mapNotNull { row ->
            fun text(key: String) = row.getValue(key).jsonPrimitive.content
            val (language, country) = text("locale").split('_')
            val hours = mapOf("hm" to "h12", "Hm" to "h23")[text("skeleton").takeLast(2)]
            val locale = Locale.Builder().setLanguage(language).setRegion(country).apply { if (hours != null) setUnicodeLocaleKeyword("hc", hours) }.build()
            val actual = IcuFormats.date(Instant.ofEpochSecond(text("at").toLong()), text("skeleton"), locale, ZoneId.of(text("zone")))
            "${text("locale")} ${text("skeleton")}: iOS ${text("text")}, here $actual".takeIf { actual != text("text") }
        }
        assertEquals(emptyList<String>(), differences)
    }
}
