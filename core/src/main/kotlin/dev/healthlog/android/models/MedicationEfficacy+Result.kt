package dev.healthlog.android.models

import dev.healthlog.android.util.KeyedDecodingContainer
import dev.healthlog.android.util.trimmingWhitespacesAndNewlines
import dev.healthlog.android.util.tryDecode
import kotlinx.serialization.KSerializer
import kotlinx.serialization.descriptors.buildClassSerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import kotlinx.serialization.json.JsonDecoder
import kotlinx.serialization.json.JsonObject

/**
 * **The sentence that says what came of it.** The server words the comparison in
 * the reader's language; the app shows it as it comes and adds nothing of its
 * own. [direction] is `lower`, `higher`, `unchanged` or null: null means that
 * one side of the start has too few readings, and the text then says which.
 */
data class EffectResult(val direction: String?, val text: String?)

/** Whatever shape it has, it costs the sentence at most, never the card. */
internal object EffectResultSerializer : KSerializer<EffectResult> {
    override val descriptor = buildClassSerialDescriptor("MedicationEfficacyDTO.EffectResult")

    override fun deserialize(decoder: Decoder): EffectResult {
        val input = decoder as JsonDecoder
        val c = KeyedDecodingContainer(input.decodeJsonElement() as? JsonObject ?: JsonObject(emptyMap()), input.json)
        return EffectResult(direction = c.tryDecode<String>("direction"), text = c.tryDecode<String>("text"))
    }

    override fun serialize(encoder: Encoder, value: EffectResult): Unit = error("only read")
}

/** Null when there is none to show. */
val MedicationEfficacyDTO.Target.resultText: String?
    get() = result?.text?.trimmingWhitespacesAndNewlines()?.ifEmpty { null }
