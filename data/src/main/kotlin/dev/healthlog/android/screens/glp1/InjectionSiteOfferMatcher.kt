package dev.healthlog.android.screens.glp1

import dev.healthlog.android.models.InjectionSite
import dev.healthlog.android.models.PaginatedIntakeEvent
import dev.healthlog.android.util.timeIntervalSince
import dev.healthlog.android.util.trimmingWhitespaces
import java.time.Instant
import kotlin.math.abs

/**
 * Which dose a site belongs to that was written down on its own, without one.
 * It is offered for a dose of the same medication within four hours of it that
 * has no site yet, and the person confirms.
 */
object InjectionSiteOfferMatcher {
    /** Seconds. */
    const val window = 4.0 * 60 * 60

    data class Offer(val localID: String, val intakeID: String, val site: InjectionSite, val takenAt: Instant) {
        val id: String
            get() = "$localID|$intakeID"
    }

    /** The newest dose first. The closest pairs find each other first, and nobody is in two of them. */
    fun offers(
        medicationID: String,
        localSites: List<InjectionSiteEntrySnapshot>,
        intakes: List<PaginatedIntakeEvent>,
        window: Double = this.window,
    ): List<Offer> {
        val open = intakes.filter { !it.skipped && it.takenAt != null && it.injectionSite?.trimmingWhitespaces().isNullOrEmpty() }
        val pairs = localSites.filter { it.medicationID == medicationID }.flatMap { row ->
            val site = row.site?.takeIf { it.serverRawValue != null } ?: return@flatMap emptyList()
            open.mapNotNull { intake ->
                val takenAt = intake.takenAt ?: return@mapNotNull null
                val distance = abs(row.injectedAt.timeIntervalSince(takenAt))
                if (distance <= window) distance to Offer(localID = row.id, intakeID = intake.id, site = site, takenAt = takenAt) else null
            }
        }.sortedWith(compareBy({ it.first }, { it.second.id }))
        val used = mutableSetOf<String>()
        val result = pairs.map { it.second }.filter { offer ->
            val isFree = "row:${offer.localID}" !in used && "dose:${offer.intakeID}" !in used
            if (isFree) used += listOf("row:${offer.localID}", "dose:${offer.intakeID}")
            isFree
        }
        return result.sortedByDescending { it.takenAt }
    }
}
// inlined: hasSite: one condition in `offers`
