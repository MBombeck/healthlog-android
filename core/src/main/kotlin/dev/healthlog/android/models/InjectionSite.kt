package dev.healthlog.android.models

import dev.healthlog.android.util.RawRepresentable
import dev.healthlog.android.util.fromRawValue
import dev.healthlog.android.util.localized
import dev.healthlog.android.util.trimmingWhitespaces
import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.PrimitiveSerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder

/** The eight places of the rotation. The raw value is the app's own spelling, the server has another. */
@Serializable(with = InjectionSite.Serializer::class)
enum class InjectionSite(override val rawValue: String) : RawRepresentable {
    abdomenLeftUpper("abdomen_left_upper"),
    abdomenRightUpper("abdomen_right_upper"),
    abdomenLeftLower("abdomen_left_lower"),
    abdomenRightLower("abdomen_right_lower"),
    thighLeft("thigh_left"),
    thighRight("thigh_right"),
    armLeft("arm_left"),
    armRight("arm_right"),

    /**
     * A place this app cannot name. It stays in an allow-list, because a list
     * that shrinks to nothing would mean "no restriction". Never sent.
     */
    unknown("__unknown__"),
    ;

    val localizedLabel: String
        get() = localized(
            when (this) {
                abdomenLeftUpper -> "med.injection.site.abdomen_left_upper"
                abdomenRightUpper -> "med.injection.site.abdomen_right_upper"
                abdomenLeftLower -> "med.injection.site.abdomen_left_lower"
                abdomenRightLower -> "med.injection.site.abdomen_right_lower"
                thighLeft -> "med.injection.site.thigh_left"
                thighRight -> "med.injection.site.thigh_right"
                armLeft -> "med.injection.site.arm_left"
                armRight -> "med.injection.site.arm_right"
                unknown -> "med.injection.site.unknown"
            },
        )

    /** The server's name for the lower quadrants leaves "lower" out. Null for [unknown]: the gate of every write. */
    val serverRawValue: String?
        get() = when (this) {
            abdomenLeftLower -> "ABDOMEN_LEFT"
            abdomenRightLower -> "ABDOMEN_RIGHT"
            abdomenLeftUpper -> "ABDOMEN_UPPER_LEFT"
            abdomenRightUpper -> "ABDOMEN_UPPER_RIGHT"
            thighLeft -> "THIGH_LEFT"
            thighRight -> "THIGH_RIGHT"
            armLeft -> "UPPER_ARM_LEFT"
            armRight -> "UPPER_ARM_RIGHT"
            unknown -> null
        }

    /** The app's own storage, as strict as Swift's: only the names above. */
    object Serializer : KSerializer<InjectionSite> {
        override val descriptor = PrimitiveSerialDescriptor("dev.healthlog.InjectionSite", PrimitiveKind.STRING)
        override fun deserialize(decoder: Decoder): InjectionSite = decoder.decodeString().let {
            entries.fromRawValue(it) ?: throw SerializationException("Unknown injection site $it")
        }

        override fun serialize(encoder: Encoder, value: InjectionSite) = encoder.encodeString(value.rawValue)
    }

    companion object {
        /** Every place the server can name. */
        val serverCases: List<InjectionSite>
            get() = entries.filter { it != unknown }

        /** Reads the server's spelling and the app's own. Null for nothing and for a name it does not know. */
        fun parse(raw: String?): InjectionSite? {
            val trimmed = raw?.trimmingWhitespaces()
            if (trimmed.isNullOrEmpty()) return null
            fromServerRawValue(trimmed.uppercase())?.let { return it }
            return entries.fromRawValue(trimmed.lowercase())?.takeIf { it != unknown }
        }

        /** An entry of an allow-list. A name it does not know stays as [unknown], only an empty one goes. */
        fun parseAllowedEntry(raw: String): InjectionSite? {
            val trimmed = raw.trimmingWhitespaces()
            if (trimmed.isEmpty()) return null
            parse(trimmed)?.let { return it }
            UnknownServerEnumLog.noteFirstSighting(
                of = trimmed, vocabulary = "injection site", consequence = "kept as a restriction, never offered or sent",
            )
            return unknown
        }

        fun fromServerRawValue(raw: String): InjectionSite? = entries.firstOrNull { it.serverRawValue == raw }
    }
}

/** The allowed places, or all eight without a list, minus the ones excluded for the whole account. */
object InjectionSiteEffectiveSet {
    fun effective(allowed: List<InjectionSite>, globalExcluded: List<InjectionSite>): List<InjectionSite> {
        val base = allowed.ifEmpty { InjectionSite.serverCases }.toSet()
        val denied = globalExcluded.toSet()
        return InjectionSite.serverCases.filter { it in base && it !in denied }
    }
}
