package dev.healthlog.android.models

import dev.healthlog.android.util.WireDate
import kotlinx.serialization.Serializable

/** What the server keeps about a GLP-1 medication beside the plan. */
@Serializable
data class Glp1DetailsDTO(
    val doseChanges: List<Glp1DoseChangeDTO>,
    val recentIntakes: List<Glp1RecentIntakeDTO>,
    val inventory: Glp1InventoryDTO? = null,
)

@Serializable
data class Glp1DoseChangeDTO(
    val id: String,
    val effectiveFrom: WireDate,
    val doseValue: Double,
    val doseUnit: String,
    val note: String? = null,
    /** The id the uploading device gave it. */
    val clientId: String? = null,
)

@Serializable
data class Glp1RecentIntakeDTO(val takenAt: WireDate? = null, val injectionSite: String? = null)

@Serializable
data class Glp1InventoryDTO(
    val pensRemaining: Int? = null,
    val dosesRemaining: Int? = null,
    val weeksOfSupply: Int? = null,
    val lowStock: Boolean,
)

/** One page of the history of a medication. */
@Serializable
data class PaginatedIntakeEnvelope(val events: List<PaginatedIntakeEvent>, val meta: PaginatedIntakeMeta)

@Serializable
data class PaginatedIntakeEvent(
    val id: String,
    val takenAt: WireDate? = null,
    val skipped: Boolean,
    val scheduledFor: WireDate,
    val injectionSite: String? = null,
    /** The server recorded it, not the person. */
    val autoRecorded: Boolean? = null,
)

@Serializable
data class PaginatedIntakeMeta(val total: Int? = null, val limit: Int? = null, val offset: Int? = null)
