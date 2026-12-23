package dev.healthlog.android.models

import dev.healthlog.android.util.RawRepresentable
import dev.healthlog.android.util.fromRawValue
import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.PrimitiveSerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder

/**
 * When a glucose value was taken. Closed on purpose, the picker lists every
 * case; the measurement row maps a word it does not know to "no context".
 */
@Serializable(with = GlucoseContext.Serializer::class)
enum class GlucoseContext(override val rawValue: String) : RawRepresentable {
    fasting("FASTING"),
    afterMeal("POSTPRANDIAL"),
    random("RANDOM"),
    bedtime("BEDTIME"),
    ;

    val id: String
        get() = rawValue

    /** A key of the string catalogue. */
    val displayResource: String
        get() = when (this) {
            fasting -> "Fasting"
            afterMeal -> "After meal"
            random -> "glucose.context.random"
            bedtime -> "Bedtime"
        }

    object Serializer : KSerializer<GlucoseContext> {
        override val descriptor = PrimitiveSerialDescriptor("dev.healthlog.GlucoseContext", PrimitiveKind.STRING)
        override fun deserialize(decoder: Decoder): GlucoseContext = decoder.decodeString().let {
            entries.fromRawValue(it) ?: throw SerializationException("Unknown glucose context $it")
        }

        override fun serialize(encoder: Encoder, value: GlucoseContext) = encoder.encodeString(value.rawValue)
    }
}
// omitted: legacyLiterals: written by iOS builds before 1.7, no Android build ever stored them
