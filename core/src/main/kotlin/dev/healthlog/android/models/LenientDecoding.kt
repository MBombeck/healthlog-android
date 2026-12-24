package dev.healthlog.android.models

import dev.healthlog.android.util.KeyedDecodingContainer
import dev.healthlog.android.util.tryOrNull
import kotlinx.serialization.KSerializer
import kotlinx.serialization.descriptors.buildClassSerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonDecoder

// Android only: what Swift writes as `try?` before a field, and as a list that
// skips the elements it cannot read.

/** `try? c.decodeIfPresent(…)`: null when it is missing, null or of another kind. */
inline fun <reified T : Any> KeyedDecodingContainer.lenient(forKey: String): T? = tryOrNull { decodeIfPresent<T>(forKey) }

/** The elements that can be read. Without a list there is none. */
inline fun <reified T : Any> KeyedDecodingContainer.lenientList(forKey: String): List<T> = tryOrNull { decodeLossyArray<T>(forKey) } ?: emptyList()

/** `try? c.nestedContainer(…)` */
fun KeyedDecodingContainer.lenientContainer(forKey: String): KeyedDecodingContainer? = tryOrNull { nestedContainer(forKey) }

/** An answer that is a bare list, of which what cannot be read drops alone. */
abstract class LenientListSerializer<Row : Any, T : Any>(name: String, private val row: KSerializer<Row>, private val create: (List<Row>) -> T) : KSerializer<T> {
    override val descriptor = buildClassSerialDescriptor(name)

    override fun deserialize(decoder: Decoder): T {
        val input = decoder as JsonDecoder
        val rows = (input.decodeJsonElement() as? JsonArray).orEmpty()
        return create(rows.mapNotNull { tryOrNull { input.json.decodeFromJsonElement(row, it) } })
    }

    override fun serialize(encoder: Encoder, value: T): Unit = error("only read")
}
