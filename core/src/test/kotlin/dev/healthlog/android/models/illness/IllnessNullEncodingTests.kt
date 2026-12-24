package dev.healthlog.android.models.illness

import dev.healthlog.android.util.hlJson
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** `IllnessNullEncodingTests.swift`: what was cleared goes out as null. The server keeps what is not named. */
class IllnessNullEncodingTests {
    private val day = "2026-03-10"

    private fun json(body: IllnessDayLogUpsert): JsonObject = hlJson.encodeToJsonElement(IllnessDayLogUpsert.serializer(), body).jsonObject

    private fun json(patch: IllnessEpisodePatch): JsonObject = hlJson.encodeToJsonElement(IllnessEpisodePatch.serializer(), patch).jsonObject

    @Test
    fun `a cleared note is null and not missing`() = assertEquals(JsonNull, json(IllnessDayLogUpsert(date = day, note = null))["note"])

    @Test
    fun `the null stands in the text that is sent`() {
        val raw = hlJson.encodeToString(IllnessDayLogUpsert.serializer(), IllnessDayLogUpsert(date = day, note = null))
        assertTrue(raw, "\"note\":null" in raw)
    }

    @Test
    fun `a note is sent as it is`() =
        assertEquals(JsonPrimitive("Fieber gesunken"), json(IllnessDayLogUpsert(date = day, note = "Fieber gesunken"))["note"])

    @Test
    fun `no impact chosen is null, and an impact of nothing is zero`() {
        assertEquals(JsonNull, json(IllnessDayLogUpsert(date = day))["functionalImpact"])
        assertEquals(JsonPrimitive(0), json(IllnessDayLogUpsert(date = day, functionalImpact = 0))["functionalImpact"])
    }

    @Test
    fun `a fever that was switched off is null`() = assertEquals(JsonNull, json(IllnessDayLogUpsert(date = day, feverC = null))["feverC"])

    @Test
    fun `no symptoms today is an empty list`() = assertEquals(JsonArray(emptyList()), json(IllnessDayLogUpsert(date = day))["symptoms"])

    @Test
    fun `an episode loses its note with a null`() {
        val patch = json(IllnessEpisodePatch(label = "Grippe", note = null))
        assertEquals(JsonNull, patch["note"])
        assertEquals(JsonPrimitive("Grippe"), patch["label"])
    }

    @Test
    fun `reopening and unlinking are nulls, and what cannot be cleared stays away`() {
        val patch = json(IllnessEpisodePatch(note = "immer noch krank"))
        for (name in listOf("label", "type", "lifecycle", "onsetAt")) assertFalse(name, name in patch)
        assertEquals(JsonNull, patch["resolvedAt"])
        assertEquals(JsonNull, patch["parentConditionId"])
        assertEquals(JsonPrimitive("immer noch krank"), patch["note"])
    }

    @Test
    fun `both nulls stand in the text that is sent`() {
        val raw = hlJson.encodeToString(IllnessEpisodePatch.serializer(), IllnessEpisodePatch())
        assertTrue(raw, "\"resolvedAt\":null" in raw && "\"parentConditionId\":null" in raw)
    }

    @Test
    fun `an end and a parent are sent as they are`() {
        val patch = json(IllnessEpisodePatch(resolvedAt = "2026-03-10T12:00:00Z", parentConditionId = "parent-1"))
        assertEquals(JsonPrimitive("2026-03-10T12:00:00Z"), patch["resolvedAt"])
        assertEquals(JsonPrimitive("parent-1"), patch["parentConditionId"])
    }
}
