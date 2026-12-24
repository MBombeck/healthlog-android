package dev.healthlog.android.util

import kotlinx.serialization.KSerializer
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.PrimitiveSerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder

/**
 * For a Swift enum with an `unknown(String)` case, which is a text on the wire
 * and keeps the word it does not know: read from any text, written back as it came.
 */
open class StringValueSerializer<T : Any>(
    name: String,
    private val write: (T) -> String,
    private val read: (String) -> T,
) : KSerializer<T> {
    override val descriptor = PrimitiveSerialDescriptor("dev.healthlog.$name", PrimitiveKind.STRING)

    override fun deserialize(decoder: Decoder): T = read(decoder.decodeString())

    override fun serialize(encoder: Encoder, value: T) = encoder.encodeString(write(value))
}

/** `flatMap { $0.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty ? nil : $0 }`: a blank text is no text. */
fun String.unlessBlank(): String? = takeUnless { it.trimmingWhitespacesAndNewlines().isEmpty() }
