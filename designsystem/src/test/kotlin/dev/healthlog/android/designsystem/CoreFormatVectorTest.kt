package dev.healthlog.android.designsystem

import dev.healthlog.android.models.BloodPressureUnit
import dev.healthlog.android.models.GlucoseUnit
import dev.healthlog.android.models.HLUnitPreference
import dev.healthlog.android.models.MedicationUnitsPerDose
import dev.healthlog.android.models.MetricKind
import dev.healthlog.android.models.MetricValueFormatter
import dev.healthlog.android.models.UnitPreferences
import dev.healthlog.android.models.WeightUnit
import dev.healthlog.android.models.canonicalValue
import dev.healthlog.android.models.detailFractionDigits
import dev.healthlog.android.models.displayDelta
import dev.healthlog.android.models.displayValue
import dev.healthlog.android.models.transform
import dev.healthlog.android.models.unitLabel
import dev.healthlog.android.screens.charts.MetricDurationFormat
import dev.healthlog.android.util.LocaleFormats
import dev.healthlog.android.util.fromRawValue
import java.io.File
import java.time.Instant
import java.time.ZoneId
import java.util.Locale
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.double
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Values, units, clocks and durations in every language and region that writes them its own way, against the iOS code (tools/vectors). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class CoreFormatVectorTest {
    private val formats = LocaleFormats.current
    private val language = Locale.getDefault()

    @Before
    fun install() {
        LocaleFormats.current = IcuFormats
    }

    @After
    fun restore() {
        LocaleFormats.current = formats
        Locale.setDefault(language)
    }

    private fun JsonObject.has(key: String) = this[key] != null && this[key] !is JsonNull
    private fun JsonObject.text(key: String) = getValue(key).jsonPrimitive.content
    private fun JsonObject.number(key: String) = getValue(key).jsonPrimitive.double

    private fun JsonObject.locale(hours: String = ""): Locale {
        val name = text("language")
        val builder = Locale.Builder().setLanguage(name.substringBefore('_')).setRegion(name.substringAfter('_', ""))
        if (hours.isNotEmpty()) builder.setUnicodeLocaleKeyword("hc", hours)
        return builder.build()
    }

    /** The gap is part of the answer, so a difference shows which one it is. */
    private fun visible(value: Any?) = value.toString().replace("\u202f", "[NNBSP]").replace("\u00a0", "[NBSP]")

    private fun compare(group: String, answer: (JsonObject) -> Map<String, Any?>) {
        val file = File(System.getProperty("healthlog.vectors.cores"), "formats.json")
        val rows = Json.parseToJsonElement(file.readText()).jsonObject.getValue(group).jsonArray.map { it.jsonObject }
        check(rows.isNotEmpty())
        val differences = rows.flatMap { row ->
            answer(row).mapNotNull { (key, actual) ->
                val expected: Any? = if (!row.has(key)) null else if (actual is Double) row.number(key) else row.text(key)
                "$row $key: iOS ${visible(expected)}, here ${visible(actual)}".takeIf { expected != actual }
            }
        }
        assertEquals("${differences.size} of $group differ", "", differences.joinToString("\n"))
    }

    @Test
    fun `values with their unit`() = compare("values") { row ->
        val locale = row.locale()
        val value = row.number("value")
        val unit = HLUnit.of(symbol = row.text("unit"))
        when {
            row.has("pair") -> mapOf("pair" to HLValueFormat.pair(value, row.number("second"), unit = unit, locale = locale))
            row.has("typed") -> mapOf(
                "typed" to HLValueFormat.number(value, grouping = false, locale = locale),
                "exact" to HLValueFormat.number(value, fractionDigits = 2..2, locale = locale),
            )
            else -> mapOf(
                "text" to HLValueFormat.string(value, unit = unit, locale = locale),
                "delta" to HLValueFormat.delta(value, unit = unit, locale = locale),
            )
        }
    }

    @Test
    fun clocks() = compare("clocks") { row ->
        val locale = row.locale(hours = row.text("hours"))
        if (row.has("clock")) {
            mapOf("clock" to HLTimeFormat.clock(minutesAfterMidnight = row.getValue("minutes").jsonPrimitive.int, locale = locale))
        } else {
            val at = Instant.ofEpochMilli(row.getValue("at").jsonPrimitive.long)
            val zone = ZoneId.of(row.text("zone"))
            mapOf(
                "short" to HLTimeFormat.shortTime(at, locale = locale, timeZone = zone),
                "seconds" to HLTimeFormat.timeWithSeconds(at, locale = locale, timeZone = zone),
            )
        }
    }

    @Test
    fun durations() = compare("durations") { row ->
        mapOf(
            "text" to HLTimeFormat.duration(row.number("seconds"), locale = row.locale()),
            "cell" to MetricDurationFormat.cell(hours = row.number("seconds") / 3600, locale = row.locale()),
        )
    }

    /** The five languages of the interface with each region they pair with. */
    @Test
    fun `every region`() = compare("regions") { row ->
        val locale = row.locale()
        fun clocks(minutes: List<Int>, locale: Locale) =
            minutes.joinToString(" | ") { HLTimeFormat.clock(minutesAfterMidnight = it, locale = locale) }
        mapOf(
            "number" to HLValueFormat.string(1234.5, unit = HLUnit.Kilograms, locale = locale),
            "large" to HLValueFormat.string(-1_234_567.8, unit = HLUnit.Plain, locale = locale),
            "percent" to HLValueFormat.string(40.5, unit = HLUnit.Percent, locale = locale),
            "clocks" to clocks(listOf(5, 485, 725, 1205), locale),
            "seconds" to HLTimeFormat.timeWithSeconds(Instant.parse("2026-06-01T20:05:09Z"), locale = locale, timeZone = ZoneId.of("UTC")),
            "twelve" to clocks(listOf(5, 485, 1205), row.locale(hours = "h12")),
            "twentyFour" to clocks(listOf(5, 485, 1205), row.locale(hours = "h23")),
            "durations" to listOf(0.0, 60.0, 3660.0, 7320.0).joinToString(" | ") { HLTimeFormat.duration(it, locale = locale) },
        )
    }

    private val accounts = mapOf(
        "metric" to UnitPreferences.standard,
        "imperial" to UnitPreferences(weight = WeightUnit.lb, system = HLUnitPreference.imperial),
        "other" to UnitPreferences(bloodPressure = BloodPressureUnit.kPa, glucose = GlucoseUnit.mmolL),
    )

    @Test
    fun `readings in the account's unit`() = compare("readings") { row ->
        Locale.setDefault(row.locale())
        val units = if (row.has("account")) accounts.getValue(row.text("account")) else UnitPreferences.standard
        when {
            row.has("hours") -> mapOf(
                "text" to MetricDurationFormat.clock(hours = row.number("hours")),
                "axis" to MetricDurationFormat.axisLabel(hours = row.number("hours")),
            )
            row.has("unitsPerDose") -> mapOf("text" to MedicationUnitsPerDose.from(decimal = row.number("unitsPerDose")).label)
            row.has("second") -> mapOf(
                "text" to MetricValueFormatter.formatBloodPressure(systolic = row.number("value"), diastolic = row.number("second"), units = units),
            )
            else -> {
                val kind = MetricKind.entries.fromRawValue(row.text("kind"))!!
                val value = row.number("value")
                val texts = mapOf(
                    "text" to MetricValueFormatter.formatScalar(value, kind = kind, units = units),
                    "series" to MetricValueFormatter.formatScalar(
                        value, kind = kind, units = units, glucose = MetricValueFormatter.GlucoseSourceState.seriesPreConvertedGlucose,
                    ),
                )
                // iOS cuts the second place of a metric that has two, see `detailFractionDigits` and MetricPrecisionTests.
                val cutOnIOS = kind.detailFractionDigits.last == 2 && units.transform(kind).fractionDigits == null
                (if (cutOnIOS) emptyMap() else texts) + mapOf(
                    "label" to units.unitLabel(kind),
                    "displayed" to units.displayValue(value, kind = kind),
                    "delta" to units.displayDelta(value, kind = kind),
                    "back" to units.canonicalValue(fromDisplayed = value, kind = kind),
                    "formatted" to units.transform(kind).formatted(value),
                )
            }
        }
    }
}
