package dev.healthlog.android.models

import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.PrimitiveSerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder

/** Where an intake row comes from. Every word is a case, so no row is ever lost to a new one. */
@Serializable(with = IntakeSource.Serializer::class)
sealed interface IntakeSource {
    data object Manual : IntakeSource

    /** Mirrored from Apple Health on an iPhone. */
    data object AppleHealth : IntakeSource

    /** A word this app does not know, kept as it came. */
    data class Other(val raw: String) : IntakeSource

    val wireValue: String
        get() = when (this) {
            is Manual -> "MANUAL"
            is AppleHealth -> "APPLE_HEALTH"
            is Other -> raw
        }

    /** A mirrored dose never gets a manual one beside it. */
    val isAppleHealth: Boolean
        get() = this == AppleHealth

    object Serializer : KSerializer<IntakeSource> {
        override val descriptor = PrimitiveSerialDescriptor("dev.healthlog.IntakeSource", PrimitiveKind.STRING)
        override fun deserialize(decoder: Decoder): IntakeSource = IntakeSource(wireValue = decoder.decodeString())
        override fun serialize(encoder: Encoder, value: IntakeSource) = encoder.encodeString(value.wireValue)
    }
}

/** Swift: `init(wireValue:)`. */
fun IntakeSource(wireValue: String): IntakeSource = when (wireValue) {
    "APPLE_HEALTH" -> IntakeSource.AppleHealth
    "MANUAL", "" -> IntakeSource.Manual
    else -> IntakeSource.Other(wireValue)
}
