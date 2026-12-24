package dev.healthlog.android.designsystem

import dev.healthlog.android.models.NutrientDisplay
import dev.healthlog.android.models.RecordedNumber
import dev.healthlog.android.util.LocaleDecimalParser
import dev.healthlog.android.util.LocaleFormats
import java.io.File
import java.util.Locale
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.double
import kotlinx.serialization.json.doubleOrNull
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

/** Readings as they are typed and written, with the formats of the device, against the iOS code (tools/vectors). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class BodyDataFormatVectorTest {
    private val formats = LocaleFormats.current

    @Before
    fun install() {
        LocaleFormats.current = IcuFormats
    }

    @After
    fun restore() {
        LocaleFormats.current = formats
    }

    private fun JsonObject.number(key: String) = getValue(key).jsonPrimitive.double
    private fun JsonObject.text(key: String) = getValue(key).jsonPrimitive.content
    private fun JsonObject.locale() = Locale.forLanguageTag(text("language").replace('_', '-'))

    private fun compare(group: String, key: String, answer: (JsonObject) -> Any?) {
        val file = File(System.getProperty("healthlog.vectors.cores"), "bodydata.json")
        val rows = Json.parseToJsonElement(file.readText()).jsonObject.getValue(group).jsonArray.map { it.jsonObject }
        check(rows.isNotEmpty())
        val differences = rows.mapNotNull { row ->
            val actual = answer(row)
            val value = row[key]?.jsonPrimitive
            val expected: Any? = if (value?.isString == true) value.contentOrNull else value?.doubleOrNull
            "$row: iOS $expected, here $actual".takeIf { expected != actual }
        }
        assertEquals("${differences.size} of $group differ", "", differences.joinToString("\n"))
    }

    @Test
    fun `a number as it is typed`() = compare("typed", "value") { LocaleDecimalParser.parse(it.text("text"), locale = it.locale()) }

    @Test
    fun `a number as it was recorded`() =
        compare("recorded", "text") { RecordedNumber.text(it.number("value"), printed = it["printed"]?.jsonPrimitive?.doubleOrNull, locale = it.locale()) }

    @Test
    fun `an amount of a nutrient`() =
        compare("amounts", "text") { NutrientDisplay.formatted(it.number("amount"), wireUnit = it.text("unit"), locale = it.locale()) }
}
