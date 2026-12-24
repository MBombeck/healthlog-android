package dev.healthlog.android.util

import java.time.Instant
import kotlinx.serialization.DeserializationStrategy
import kotlinx.serialization.KSerializer
import kotlinx.serialization.SerializationException
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.descriptors.buildClassSerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonDecoder
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonEncoder
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.serializer

/**
 * Swift's keyed container, so a hand-written `init(from:)` is transferred line
 * by line instead of being guessed from its effect.
 *
 * It is as strict as Swift: "5" is not a number and 5 is not a text.
 * kotlinx.serialization alone would accept the first, and a `try?` that yields
 * nil on iOS would yield 5 here.
 */
class KeyedDecodingContainer(val values: JsonObject, val json: Json) {
    fun contains(key: String): Boolean = key in values

    fun decodeNil(forKey: String): Boolean = value(forKey) is JsonNull

    inline fun <reified T : Any> decode(forKey: String): T = decode(value(forKey), serializer<T>())

    inline fun <reified T : Any> decodeIfPresent(forKey: String): T? =
        values[forKey]?.takeUnless { it is JsonNull }?.let { decode(it, serializer<T>()) }

    /** For a type that is only known as a serializer. */
    fun <T : Any> decodeIfPresent(forKey: String, serializer: DeserializationStrategy<T>): T? =
        values[forKey]?.takeUnless { it is JsonNull }?.let { decode(it, serializer) }

    /** `decode(Date.self, forKey:)`. `Instant` has no serializer of its own, so dates have their own functions. */
    fun decodeDate(forKey: String): Instant = decode(value(forKey), WireDateSerializer)

    fun decodeDateIfPresent(forKey: String): Instant? =
        values[forKey]?.takeUnless { it is JsonNull }?.let { decode(it, WireDateSerializer) }

    /** Keeps every element that decodes and skips the others. A missing or null list is empty. */
    inline fun <reified T : Any> decodeLossyArray(forKey: String): List<T> {
        if (!contains(forKey) || decodeNil(forKey)) return emptyList()
        val array = value(forKey) as? JsonArray ?: throw SerializationException("$forKey is not a list")
        return array.mapNotNull { tryOrNull { decode(it, serializer<T>()) } }
    }

    fun nestedContainer(forKey: String): KeyedDecodingContainer =
        KeyedDecodingContainer(value(forKey) as? JsonObject ?: throw SerializationException("$forKey is not an object"), json)

    @PublishedApi
    internal fun value(forKey: String): JsonElement =
        values[forKey] ?: throw SerializationException("No value for key $forKey")

    @PublishedApi
    @Suppress("UNCHECKED_CAST")
    internal fun <T> decode(element: JsonElement, serializer: DeserializationStrategy<T>): T {
        val kind = serializer.descriptor.kind as? PrimitiveKind
        if (kind == null || !serializer.descriptor.serialName.startsWith("kotlin.")) {
            return json.decodeFromJsonElement(serializer, element)
        }
        val primitive = element as? JsonPrimitive ?: throw SerializationException("Expected $kind")
        if (primitive.isString != (kind == PrimitiveKind.STRING)) throw SerializationException("Expected $kind")
        val content = primitive.content
        // 30.0 is a valid Int in Swift.
        val whole = lazy { content.toBigDecimalOrNull()?.takeIf { it.stripTrailingZeros().scale() <= 0 } }
        val value: Any? = when (kind) {
            PrimitiveKind.STRING -> content
            PrimitiveKind.BOOLEAN -> content.toBooleanStrictOrNull()
            PrimitiveKind.INT -> whole.value?.takeIf { it.abs() <= Int.MAX_VALUE.toBigDecimal() }?.toInt()
            PrimitiveKind.LONG -> whole.value?.takeIf { it.abs() <= Long.MAX_VALUE.toBigDecimal() }?.toLong()
            PrimitiveKind.DOUBLE -> content.toDoubleOrNull()
            PrimitiveKind.FLOAT -> content.toFloatOrNull()
            else -> null
        }
        return value as T ?: throw SerializationException("Expected $kind")
    }
}

/** Collects what `encode(to:)` writes. */
class KeyedEncodingContainer(val json: Json) {
    @PublishedApi
    internal val values = mutableMapOf<String, JsonElement>()

    inline fun <reified T : Any> encode(value: T, forKey: String) {
        values[forKey] = json.encodeToJsonElement(serializer<T>(), value)
    }

    inline fun <reified T : Any> encodeIfPresent(value: T?, forKey: String) {
        if (value != null) encode(value, forKey)
    }

    fun encodeDate(value: Instant, forKey: String) {
        values[forKey] = JsonPrimitive(iso8601(value))
    }

    fun encodeNil(forKey: String) {
        values[forKey] = JsonNull
    }

    internal fun finish() = JsonObject(values)
}

/** Base for a type whose Swift original writes `init(from:)` or `encode(to:)` by hand. */
abstract class HandWrittenCodable<T : Any>(
    name: String,
    /** `try? decoder.container(…)`: what is no object reads like an empty one, instead of taking the values around it along. */
    private val readsAnything: Boolean = false,
) : KSerializer<T> {
    override val descriptor: SerialDescriptor = buildClassSerialDescriptor(name)

    protected abstract fun init(c: KeyedDecodingContainer): T

    protected open fun encode(value: T, c: KeyedEncodingContainer): Unit =
        throw SerializationException("${descriptor.serialName} is only read")

    final override fun deserialize(decoder: Decoder): T {
        val input = decoder as JsonDecoder
        val values = input.decodeJsonElement() as? JsonObject
            ?: if (readsAnything) JsonObject(emptyMap()) else throw SerializationException("${descriptor.serialName} is not an object")
        return init(KeyedDecodingContainer(values, input.json))
    }

    final override fun serialize(encoder: Encoder, value: T) {
        val output = encoder as JsonEncoder
        output.encodeJsonElement(KeyedEncodingContainer(output.json).also { encode(value, it) }.finish())
    }
}
