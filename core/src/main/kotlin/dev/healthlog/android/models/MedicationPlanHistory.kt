package dev.healthlog.android.models

import dev.healthlog.android.util.WireDate
import kotlinx.serialization.Serializable

/**
 * **`GET /api/medications/{id}/schedule-revisions`**.
 *
 * Every change of a plan closes the one before it: the server keeps its times
 * and from when to when it held, and grades the doses of that time by it.
 */
@Serializable
data class MedicationPlanHistory(
    /** Closed plans, the newest first. */
    val revisions: List<Revision>,
) {
    @Serializable
    data class Revision(
        val id: String,
        val validFrom: WireDate,
        val validUntil: WireDate,
        /** Empty for a stretch without a plan (as needed, or not tracked). */
        val entries: List<Entry>,
    )

    /**
     * One row of a closed plan. The answer leaves the rhythm out (daily,
     * Mondays, every two weeks), so the list can name the times but not how often.
     */
    @Serializable
    data class Entry(val timesOfDay: List<String>, val dose: String? = null)
}
