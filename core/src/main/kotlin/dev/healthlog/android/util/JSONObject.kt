package dev.healthlog.android.util

import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.serializer

/** `JSONSerialization.jsonObject(with:) as? [String: Any]` */
fun jsonObject(with: ByteArray): JsonObject? = tryOrNull { hlJson.parseToJsonElement(with.decodeToString()) as? JsonObject }

/** `as? String` */
val JsonElement?.stringValue: String?
    get() = (this as? JsonPrimitive)?.takeIf { it.isString }?.content

/** `as? Double`: a number, never a text that looks like one. */
val JsonElement?.doubleValue: Double?
    get() = (this as? JsonPrimitive)?.takeUnless { it.isString }?.content?.toDoubleOrNull()

/** `JSONDecoder.hlDefault.decode(_:from:)` */
inline fun <reified T> decodeJSON(data: ByteArray): T = hlJson.decodeFromString(serializer<T>(), data.decodeToString())

/** `JSONEncoder.hlDefault.encode(_:)` */
inline fun <reified T> encodeJSON(value: T): ByteArray = hlJson.encodeToString(serializer<T>(), value).encodeToByteArray()
