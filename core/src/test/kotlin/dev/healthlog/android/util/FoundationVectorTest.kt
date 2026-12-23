package dev.healthlog.android.util

import dev.healthlog.android.Vectors
import dev.healthlog.android.models.MedicationDoseHistoryRow
import java.time.Instant
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.double
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import org.junit.Assert.assertEquals
import org.junit.Test

/** Kotlin against what the Swift code answered to the same input. */
class FoundationVectorTest {
    private fun JsonObject.text(key: String) = getValue(key).jsonPrimitive.content
    private fun JsonObject.number(key: String) = getValue(key).jsonPrimitive.double
    private fun JsonObject.whole(key: String) = get(key)?.jsonPrimitive?.long

    @Test
    fun rounding() = Vectors.rows("rounding").forEach {
        assertEquals("${it["input"]}", it.number("rounded"), it.number("input").rounded(), 0.0)
    }

    @Test
    fun `numbers inside a string`() = Vectors.rows("descriptions").forEach {
        // JSON has no negative zero.
        val input = if (it.text("text") == "-0.0") -0.0 else it.number("input")
        assertEquals(it.text("text"), input.swiftDescription())
    }

    @Test
    fun `dates read`() = Vectors.rows("datesRead").forEach {
        assertEquals(it.text("text"), it.whole("milliseconds"), iso8601WithFractionalOrDayKey(it.text("text"))?.toEpochMilli())
    }

    @Test
    fun `dates written`() = Vectors.rows("datesWritten").forEach {
        assertEquals(it.text("text"), iso8601(Instant.ofEpochMilli(it.whole("milliseconds")!!)))
    }

    @Test
    fun `row ids`() = Vectors.rows("doseHistoryIDs").forEach {
        val row = MedicationDoseHistoryRow(
            kind = "slot",
            at = Instant.ofEpochMilli(it.whole("milliseconds")!!),
            timeOfDay = it["timeOfDay"]?.jsonPrimitive?.contentOrNull,
            statusRaw = "missed",
        )
        assertEquals(it.text("id"), row.id)
    }
}
