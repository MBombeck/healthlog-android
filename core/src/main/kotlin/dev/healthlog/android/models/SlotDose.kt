package dev.healthlog.android.models

import dev.healthlog.android.util.HandWrittenCodable
import dev.healthlog.android.util.KeyedDecodingContainer
import dev.healthlog.android.util.KeyedEncodingContainer
import dev.healthlog.android.util.fromRawValue
import dev.healthlog.android.util.localized
import dev.healthlog.android.util.tryOrNull
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.descriptors.buildClassSerialDescriptor
import kotlinx.serialization.descriptors.nullable
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import kotlinx.serialization.json.JsonDecoder
import kotlinx.serialization.json.JsonObject

/** The amount of one dose as the server resolved it from the plan the dose belongs to. */
@Serializable(with = SlotDose.Serializer::class)
data class SlotDose(
    val dose: String? = null,
    /** From the stock. Never named without [unit]. */
    val units: Double? = null,
    val unit: String? = null,
    /** Another amount than the medication says. */
    val differs: Boolean = false,
    /** Two plans with different amounts share the minute. */
    val ambiguous: Boolean = false,
) {
    /** In the order every client keeps: no amount where two meet, the text, the counted units, the hint. */
    val planned: PlannedDose
        get() {
            if (ambiguous) return PlannedDose(localized("med.dose.amount.byPlan"), stored = "")
            if (!dose.isNullOrBlank()) return MedicationSlotDose.named(dose)
            val counted = MedicationDoseUnit.entries.fromRawValue(unit)
            if (units != null && units > 0 && counted != null) return MedicationSlotDose.counted(units, counted)
            return if (differs) PlannedDose(localized("med.dose.amount.other"), stored = "") else PlannedDose.unknown
        }

    internal object Serializer : HandWrittenCodable<SlotDose>("SlotDose") {
        override fun init(c: KeyedDecodingContainer) = SlotDose(
            dose = tryOrNull { c.decodeIfPresent<String>("dose") },
            units = tryOrNull { c.decodeIfPresent<Double>("units") },
            unit = tryOrNull { c.decodeIfPresent<String>("unit") },
            differs = tryOrNull { c.decodeIfPresent<Boolean>("differs") } == true,
            ambiguous = tryOrNull { c.decodeIfPresent<Boolean>("ambiguous") } == true,
        )

        override fun encode(value: SlotDose, c: KeyedEncodingContainer) {
            c.encodeIfPresent(value.dose, "dose")
            c.encodeIfPresent(value.units, "units")
            c.encodeIfPresent(value.unit, "unit")
            c.encode(value.differs, "differs")
            c.encode(value.ambiguous, "ambiguous")
        }
    }
}

/**
 * What the server said about an amount. Nothing ([unsaid], an older server) leaves it to the rule of the app; a null it
 * did say means that nobody knows the amount, and then none is shown, that of the medication neither.
 */
@Serializable(with = SlotDoseAnswer.Serializer::class)
data class SlotDoseAnswer(val isSaid: Boolean, val dose: SlotDose?) {
    fun or(own: () -> PlannedDose): PlannedDose = if (isSaid) dose?.planned ?: PlannedDose.unknown else own()

    companion object {
        val unsaid = SlotDoseAnswer(isSaid = false, dose = null)

        fun of(dose: SlotDose?) = SlotDoseAnswer(isSaid = true, dose = dose)

        /** An answer of a shape the app does not know names no amount. */
        internal fun read(c: KeyedDecodingContainer, key: String): SlotDoseAnswer =
            if (c.contains(key)) of(tryOrNull { c.decodeIfPresent<SlotDose>(key) }) else unsaid
    }

    internal fun write(c: KeyedEncodingContainer, key: String) {
        if (!isSaid) return
        if (dose == null) c.encodeNil(key) else c.encode(dose, key)
    }

    /** For a type whose fields are read by themselves. Such a field is left out while it is [unsaid]. */
    @OptIn(ExperimentalSerializationApi::class)
    internal object Serializer : KSerializer<SlotDoseAnswer> {
        override val descriptor = buildClassSerialDescriptor("SlotDoseAnswer").nullable

        override fun deserialize(decoder: Decoder): SlotDoseAnswer {
            val input = decoder as JsonDecoder
            val value = input.decodeJsonElement() as? JsonObject
            return of(value?.let { tryOrNull { input.json.decodeFromJsonElement(SlotDose.Serializer, it) } })
        }

        override fun serialize(encoder: Encoder, value: SlotDoseAnswer) =
            if (value.dose == null) encoder.encodeNull() else encoder.encodeSerializableValue(SlotDose.Serializer, value.dose)
    }
}
