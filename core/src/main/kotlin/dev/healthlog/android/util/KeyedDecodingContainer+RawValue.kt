package dev.healthlog.android.util

import java.time.Instant
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.decodeFromJsonElement
import kotlinx.serialization.serializer

/**
 * `decode(X.self, forKey:)` of a Swift enum that is `Codable` by its raw value
 * alone: a word it does not know is an error, and the `try?` around it makes
 * that nothing. The enum itself names no serializer, so it can never take a
 * list with it.
 */
inline fun <reified T> KeyedDecodingContainer.decodeRaw(forKey: String): T where T : Enum<T>, T : RawRepresentable {
    val raw = decode<String>(forKey)
    return enumValues<T>().asIterable().fromRawValue(raw) ?: throw SerializationException("$raw is no value of $forKey")
}

/** `decodeIfPresent` of the same. */
inline fun <reified T> KeyedDecodingContainer.decodeRawIfPresent(forKey: String): T? where T : Enum<T>, T : RawRepresentable =
    if (!contains(forKey) || decodeNil(forKey)) null else decodeRaw<T>(forKey)

/** `try? c.decodeIfPresent(…)`, the most frequent line of the tolerant decoders. */
inline fun <reified T : Any> KeyedDecodingContainer.tryDecode(forKey: String): T? = tryOrNull { decodeIfPresent<T>(forKey) }

/** `[String: Lossy]`: every entry that decodes, null when there is no object at all. */
inline fun <reified T : Any> KeyedDecodingContainer.decodeLossyMap(forKey: String): Map<String, T>? =
    (values[forKey] as? JsonObject)?.entries?.mapNotNull { (key, element) ->
        tryOrNull { json.decodeFromJsonElement(serializer<T>(), element) }?.let { key to it }
    }?.toMap()

fun KeyedEncodingContainer.encodeRawIfPresent(value: RawRepresentable?, forKey: String) = encodeIfPresent(value?.rawValue, forKey)

fun KeyedEncodingContainer.encodeDateIfPresent(value: Instant?, forKey: String) {
    if (value != null) encodeDate(value, forKey)
}
