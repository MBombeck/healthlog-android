package dev.healthlog.android.models

import dev.healthlog.android.util.KeyedDecodingContainer
import dev.healthlog.android.util.localized
import dev.healthlog.android.util.tryDecode
import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.descriptors.buildClassSerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import kotlinx.serialization.json.JsonDecoder
import kotlinx.serialization.json.JsonObject

/**
 * **What one day carries over to the next.** When it is a lot, the comparison is
 * less certain than it looks, and one line under the card says so. The app reads
 * only that word of the server's fit and works out nothing from it.
 */
data class Segmented(val fit: Fit?) {
    @Serializable
    data class Fit(val autocorrelationCaveat: Boolean? = null)
}

/** Whatever shape it has, it costs the line at most, never the card. */
internal object SegmentedSerializer : KSerializer<Segmented> {
    override val descriptor = buildClassSerialDescriptor("MedicationEfficacyDTO.Segmented")

    override fun deserialize(decoder: Decoder): Segmented {
        val input = decoder as JsonDecoder
        val c = KeyedDecodingContainer(input.decodeJsonElement() as? JsonObject ?: JsonObject(emptyMap()), input.json)
        return Segmented(fit = c.tryDecode<Segmented.Fit>("fit"))
    }

    override fun serialize(encoder: Encoder, value: Segmented): Unit = error("only read")
}

val MedicationEfficacyDTO.Target.showsAutocorrelationCaveat: Boolean
    get() = segmented?.fit?.autocorrelationCaveat == true

/** The line under the card, or null. */
val MedicationEfficacyDTO.Target.autocorrelationCaveatText: String?
    get() = if (showsAutocorrelationCaveat) localized("med.wirkung.autocorrelationCaveat") else null
