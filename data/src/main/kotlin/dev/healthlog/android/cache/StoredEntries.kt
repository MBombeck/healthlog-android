package dev.healthlog.android.cache

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/** The stored answers as they lie on the shelf, for a change that needs no model. */
internal object StoredEntries {
    /** [payload] without the entries of its lists that carry one of [ids]. Null when it has none of them. */
    fun without(ids: Collection<String>, payload: ByteArray, idField: String): ByteArray? {
        val text = payload.decodeToString()
        if (ids.none { it in text }) return null
        val stored = Json.parseToJsonElement(text)
        val left = stored.without(ids.toSet(), idField)
        return if (left == stored) null else left.toString().encodeToByteArray()
    }

    private fun JsonElement.without(ids: Set<String>, idField: String): JsonElement = when (this) {
        is JsonArray -> JsonArray(filterNot { ((it as? JsonObject)?.get(idField) as? JsonPrimitive)?.content in ids }.map { it.without(ids, idField) })
        is JsonObject -> JsonObject(mapValues { it.value.without(ids, idField) })
        is JsonPrimitive -> this
    }
}
