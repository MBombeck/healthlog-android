package dev.healthlog.android.models

import dev.healthlog.android.util.WireDate
import dev.healthlog.android.util.tryOrNull
import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.nullable
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import kotlinx.serialization.json.JsonDecoder
import kotlinx.serialization.json.decodeFromJsonElement
import kotlinx.serialization.serializer

/** One entry of the logbook of side effects, as the server keeps it. */
@Serializable
data class MedicationSideEffectDTO(
    val id: String,
    val userId: String,
    val medicationId: String,
    /** The server derives it from [entry]. */
    val category: String,
    /** `NAUSEA`. See `SideEffectKind`. */
    val entry: String,
    /** 1 to 5. */
    val severity: Int,
    val occurredAt: WireDate,
    val notes: String? = null,
    val createdAt: WireDate? = null,
    val updatedAt: WireDate? = null,
    /** The entry in the reader's language, also for one this app does not know. */
    val entryLabel: String? = null,
    /** A note is stored that the server cannot read; [notes] is null then. */
    val notesUnreadable: Boolean? = null,
)

@Serializable
data class MedicationSideEffectListDTO(
    val items: List<MedicationSideEffectDTO>,
    val meta: Meta,
    /** What can be logged for this medication. The list never fails over it. */
    @Serializable(with = LenientTaxonomy::class) val taxonomy: SideEffectTaxonomy? = null,
) {
    @Serializable
    data class Meta(val total: Int)
}

/** The category is not sent. The server knows it. */
@Serializable
data class MedicationSideEffectCreate(val entry: String, val severity: Int, val occurredAt: WireDate? = null, val notes: String? = null)

@Serializable
data class MedicationMutationAck(val id: String, val deleted: Boolean)

/** Null for a shape this app cannot read, and for one that offers nothing. */
internal object LenientTaxonomy : KSerializer<SideEffectTaxonomy?> {
    private val inner = SideEffectTaxonomy.serializer().nullable
    override val descriptor = inner.descriptor

    override fun deserialize(decoder: Decoder): SideEffectTaxonomy? {
        val input = decoder as JsonDecoder
        val element = input.decodeJsonElement()
        return tryOrNull { input.json.decodeFromJsonElement(inner, element) }?.takeIf { it.entries.isNotEmpty() }
    }

    override fun serialize(encoder: Encoder, value: SideEffectTaxonomy?) = inner.serialize(encoder, value)
}
