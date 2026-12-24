package dev.healthlog.android.models

import dev.healthlog.android.util.WireDate
import kotlinx.serialization.Serializable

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
)

@Serializable
data class MedicationSideEffectListDTO(val items: List<MedicationSideEffectDTO>, val meta: Meta) {
    @Serializable
    data class Meta(val total: Int)
}

/** The category is not sent. The server knows it. */
@Serializable
data class MedicationSideEffectCreate(val entry: String, val severity: Int, val occurredAt: WireDate? = null, val notes: String? = null)

@Serializable
data class MedicationMutationAck(val id: String, val deleted: Boolean)
