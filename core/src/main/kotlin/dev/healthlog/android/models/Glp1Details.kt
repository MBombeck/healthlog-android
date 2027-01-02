package dev.healthlog.android.models

import dev.healthlog.android.util.PlannedDate
import dev.healthlog.android.util.WireDate
import kotlinx.serialization.Serializable
import kotlinx.serialization.Transient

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
    val scheduledFor: PlannedDate,
    val injectionSite: String? = null,
    /** The server recorded it, not the person. */
    val autoRecorded: Boolean? = null,
    /** Which state of the row this is. A delete names it, so it never removes a dose recorded since. iOS reads none of these four here. */
    val syncVersion: Int? = null,
    /** The key a dose of this device went out under. Finds its row when the answer was lost. */
    val idempotencyKey: String? = null,
    val takenVia: String? = null,
    /** What was taken, when it was not the planned dose. A deleted entry that is brought back says it again. */
    val doseTaken: String? = null,
    /** Entered here and not sent yet, see `withWaitingDoses`. */
    @Transient val waits: Boolean = false,
)

@Serializable
data class PaginatedIntakeMeta(val total: Int? = null, val limit: Int? = null, val offset: Int? = null)
// omitted: updatedAt: a delete is held against what the page showed, see SeenIntake
