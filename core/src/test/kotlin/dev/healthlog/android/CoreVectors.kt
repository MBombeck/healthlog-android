package dev.healthlog.android

import dev.healthlog.android.models.Medication
import dev.healthlog.android.models.MedicationWireDTO
import dev.healthlog.android.models.TimeOfDay
import dev.healthlog.android.models.toDomain
import dev.healthlog.android.util.hlJson
import java.io.File
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import java.util.Locale
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.double
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import org.junit.Assert.assertEquals

/** One line of tools/vectors/values: what went into the Swift code and what came out. */
internal class VectorRow(private val values: JsonObject) {
    private val used = mutableSetOf<String>()

    /** The keys nobody asked for: an answer of the Swift code that nothing here is compared with. */
    val unused: Set<String>
        get() = values.keys - used

    private fun value(key: String): JsonElement = values.getValue(key).also { used += key }

    operator fun get(key: String): JsonElement? = values[key].also { used += key }.takeUnless { it is JsonNull }

    fun text(key: String): String = value(key).jsonPrimitive.content
    fun textOrNull(key: String): String? = get(key)?.jsonPrimitive?.content
    fun number(key: String): Double = value(key).jsonPrimitive.double
    fun numberOrNull(key: String): Double? = get(key)?.jsonPrimitive?.double
    fun int(key: String): Int = value(key).jsonPrimitive.int
    fun flag(key: String): Boolean = value(key).jsonPrimitive.boolean
    fun instant(key: String): Instant = Instant.ofEpochMilli(value(key).jsonPrimitive.long)
    fun instantOrNull(key: String): Instant? = get(key)?.let { Instant.ofEpochMilli(it.jsonPrimitive.long) }
    fun zone(key: String = "zone"): ZoneId = ZoneId.of(text(key))
    fun list(key: String): List<JsonElement> = value(key).jsonArray
    fun numbers(key: String): List<Double> = list(key).map { it.jsonPrimitive.double }
    fun instants(key: String): List<Instant> = list(key).map { Instant.ofEpochMilli(it.jsonPrimitive.long) }
    fun rows(key: String): List<VectorRow> = list(key).map { VectorRow(it.jsonObject) }
    fun medication(): Medication = hlJson.decodeFromString<MedicationWireDTO>(text("medication")).toDomain()

    override fun toString(): String = values.toString().take(400)
}

internal object CoreVectors {
    fun rows(file: String, group: String): List<VectorRow> {
        val text = File(System.getProperty("healthlog.vectors.cores"), "$file.json").readText()
        val rows = Json.parseToJsonElement(text).jsonObject.getValue(group).jsonArray
        check(rows.isNotEmpty()) { "$file has no $group" }
        return rows.map { VectorRow(it.jsonObject) }
    }

    /**
     * Runs every row through [answer] and compares each value it names. Reports
     * all rows that differ, not the first. [labels] are the keys that only name
     * the row; any other key nobody reads fails too, so no answer of the Swift
     * code goes unchecked.
     */
    fun compare(file: String, group: String, vararg labels: String, answer: (VectorRow) -> Map<String, Any?>) {
        val rows = rows(file, group)
        // The Swift code answered in English. A number reads "0,5" on a German computer.
        val language = Locale.getDefault()
        Locale.setDefault(Locale.US)
        val differences = try {
            rows.flatMap { row -> differences(row, answer(row)) }
        } finally {
            Locale.setDefault(language)
        }
        assertEquals("${differences.size} of $file.$group differ", "", differences.take(12).joinToString("\n"))
        assertEquals("$file.$group has answers nothing is compared with", emptySet<String>(), rows.flatMap { it.unused }.toSet() - labels.toSet())
    }

    fun differences(row: VectorRow, answer: Map<String, Any?>): List<String> = answer.mapNotNull { (key, actual) ->
        "$key: iOS ${row[key]}, here ${json(actual)}   in $row".takeUnless { same(row[key] ?: JsonNull, json(actual)) }
    }

    /**
     * iOS 1.8.0 took the second of two times and left out the jump of the clocks for one that never comes. The rule since
     * then, written out apart from the code: the first of two, and later by the jump. [ios] is what 1.8.0 made of [time].
     */
    fun byTheRule(ios: Instant, time: TimeOfDay, zone: ZoneId): Instant {
        val day = ios.atZone(zone).toLocalDate()
        return listOf(day, day.plusDays(1)).map { it.atTime(time.hour, time.minute).atZone(zone).toInstant() }
            .firstOrNull { Duration.between(it, ios).abs() <= Duration.ofHours(1) } ?: ios
    }

    fun json(value: Any?): JsonElement = when (value) {
        null -> JsonNull
        is JsonElement -> value
        is Instant -> JsonPrimitive(value.toEpochMilli())
        is Boolean -> JsonPrimitive(value)
        is Number -> JsonPrimitive(value)
        is Iterable<*> -> JsonArray(value.map { json(it) })
        is Map<*, *> -> JsonObject(value.entries.associate { it.key.toString() to json(it.value) })
        else -> JsonPrimitive(value.toString())
    }

    /** 30 and 30.0 are one number, and a key with null is a missing one. Numbers have to be equal to the last bit. */
    fun same(expected: JsonElement, actual: JsonElement): Boolean = when {
        expected is JsonObject && actual is JsonObject -> (expected.keys + actual.keys).all { key ->
            same(expected[key] ?: JsonNull, actual[key] ?: JsonNull)
        }
        expected is JsonArray && actual is JsonArray ->
            expected.size == actual.size && expected.indices.all { same(expected[it], actual[it]) }
        expected is JsonPrimitive && actual is JsonPrimitive -> when {
            expected is JsonNull || actual is JsonNull -> expected == actual
            expected.isString != actual.isString -> false
            expected.isString -> expected.content == actual.content
            expected.booleanOrNull != null || actual.booleanOrNull != null -> expected.booleanOrNull == actual.booleanOrNull
            else -> expected.doubleOrNull == actual.doubleOrNull
        }
        else -> false
    }
}
