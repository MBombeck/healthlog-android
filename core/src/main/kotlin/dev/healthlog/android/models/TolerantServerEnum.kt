package dev.healthlog.android.models

import dev.healthlog.android.util.RawRepresentable
import dev.healthlog.android.util.fromRawValue
import kotlinx.serialization.KSerializer
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.PrimitiveSerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder

/**
 * An enum the server may extend without this app knowing. A new value decodes
 * as [unknownFallback]; it must never take the row or the list with it.
 *
 * Swift puts the static requirements on the enum. Here they live in the
 * serializer the enum names, see PORTING.md, "Tolerant enums".
 */
abstract class TolerantServerEnum<T>(
    private val cases: List<T>,
    val unknownFallback: T,
    val wireVocabulary: String = "server enum",
) : KSerializer<T> where T : Enum<T>, T : RawRepresentable {
    override val descriptor = PrimitiveSerialDescriptor("dev.healthlog.TolerantServerEnum/$wireVocabulary", PrimitiveKind.STRING)

    /** A second spelling to try before giving up. */
    open fun normalizedWireValue(raw: String): String? = null

    /** Swift: `init(wireValue:)`. */
    fun of(wireValue: String): T {
        cases.fromRawValue(wireValue)?.let { return it }
        cases.fromRawValue(normalizedWireValue(wireValue))?.let { return it }
        UnknownServerEnumLog.noteFirstSighting(
            of = wireValue, vocabulary = wireVocabulary, consequence = "decoded as the neutral fallback case",
        )
        return unknownFallback
    }

    override fun deserialize(decoder: Decoder): T = of(wireValue = decoder.decodeString())

    override fun serialize(encoder: Encoder, value: T) = encoder.encodeString(value.rawValue)
}
// omitted: SkippedJSONValue: a JSON tree has no read position to move past a broken element
