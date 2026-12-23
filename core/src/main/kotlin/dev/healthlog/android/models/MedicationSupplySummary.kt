package dev.healthlog.android.models

import kotlinx.serialization.Serializable

/** What the open containers hold together, and what sits in expired ones. All of it the server's. */
@Serializable
data class MedicationSupplySummary(
    val unitsRemaining: Double,
    val unitsTotal: Double,
    val dosesRemaining: Double,
    val dosesTotal: Double,
    val expiredUnits: Double,
)
