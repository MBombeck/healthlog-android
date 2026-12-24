package dev.healthlog.android.screens.glp1

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.healthlog.android.models.InjectionSite
import dev.healthlog.android.models.PaginatedIntakeEvent
import dev.healthlog.android.repositories.SeenIntake
import dev.healthlog.android.repositories.isInjectionSiteDisallowed
import dev.healthlog.android.stores.LogoutClearable
import dev.healthlog.android.stores.asHLError
import dev.healthlog.android.util.HLError
import dev.healthlog.android.util.localized
import dev.healthlog.android.util.tryOrNull
import java.time.Instant
import java.util.UUID
import kotlinx.coroutines.CancellationException

/**
 * Where the last dose went in, and where the next one could. A site belongs to
 * a dose and is written on it. One that was once written down on its own is
 * offered for the dose it fits, and the person confirms.
 */
class InjectionSiteStore(val medicationID: String, private val repo: GLP1LocalRepository, private val historyLimit: Int = 24) : LogoutClearable {
    var localSites: List<InjectionSiteEntrySnapshot> by mutableStateOf(emptyList())
        private set
    var serverIntakes: List<PaginatedIntakeEvent> by mutableStateOf(emptyList())
        private set
    var error: HLError? by mutableStateOf(null)
        private set

    /** One sentence when the medication does not allow the site. */
    var notice: String? by mutableStateOf(null)
        private set
    var isLoading by mutableStateOf(false)
        private set
    var isSaving by mutableStateOf(false)
        private set

    /** Refused once, they are not offered again. */
    private var refusedOffers: Set<String> by mutableStateOf(emptySet())

    suspend fun load(serverIntakes: List<PaginatedIntakeEvent>) {
        this.serverIntakes = serverIntakes
        isLoading = true
        error = null
        try {
            localSites = repo.sites(medicationID = medicationID, limit = historyLimit)
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (failure: Exception) {
            error = failure.asHLError()
        } finally {
            isLoading = false
        }
    }

    // MARK: - Site on a recorded dose

    val lastInjection: PaginatedIntakeEvent?
        get() = serverIntakes.filter { !it.skipped && it.takenAt != null }.maxByOrNull { it.takenAt ?: Instant.MIN }

    val lastInjectionSite: InjectionSite?
        get() = InjectionSite.parse(lastInjection?.injectionSite)

    val canSetSite: Boolean
        get() = repo.doseChangeServer != null && lastInjection != null

    /** Null takes it away. */
    suspend fun setSiteOnLastInjection(site: InjectionSite?): Boolean {
        val intake = lastInjection ?: return false
        return write(site = site, intake = intake)
    }

    val offers: List<InjectionSiteOfferMatcher.Offer>
        get() = if (repo.doseChangeServer == null) {
            emptyList()
        } else {
            InjectionSiteOfferMatcher.offers(medicationID = medicationID, localSites = localSites, intakes = serverIntakes).filter { it.id !in refusedOffers }
        }

    /** Once the server has it, the one on the phone goes. */
    suspend fun apply(offer: InjectionSiteOfferMatcher.Offer): Boolean {
        val intake = serverIntakes.firstOrNull { it.id == offer.intakeID } ?: return false
        val written = write(site = offer.site, intake = intake)
        if (written) {
            tryOrNull { repo.deleteSite(id = offer.localID) }
            localSites = localSites.filter { it.id != offer.localID }
        } else if (notice != null) {
            refusedOffers = refusedOffers + offer.id
        }
        return written
    }

    suspend fun delete(id: String): Boolean {
        error = null
        return try {
            repo.deleteSite(id = id)
            localSites = localSites.filter { it.id != id }
            true
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (failure: Exception) {
            error = failure.asHLError()
            false
        }
    }

    /** One that waits in the outbox counts as done. */
    private suspend fun write(site: InjectionSite?, intake: PaginatedIntakeEvent): Boolean {
        val server = repo.doseChangeServer
        if (server == null || isSaving) return false
        isSaving = true
        error = null
        notice = null
        try {
            server.setInjectionSite(medicationID = medicationID, intakeID = intake.id, site = site, shown = SeenIntake.shown(intake))
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (failure: Exception) {
            val mapped = failure.asHLError()
            if (mapped.isInjectionSiteDisallowed) {
                notice = disallowedSentence
                return false
            }
            if (!mapped.shouldPersistToOutbox) {
                error = mapped
                return false
            }
        } finally {
            isSaving = false
        }
        serverIntakes = serverIntakes.map { if (it.id == intake.id) it.copy(injectionSite = site?.serverRawValue) else it }
        return true
    }

    // MARK: - Derived data

    /** The newest first, those of the doses and those of the phone. */
    val mergedHistory: List<InjectionSiteRecord>
        get() {
            val local = localSites.mapNotNull { row ->
                row.site?.let { InjectionSiteRecord(id = row.id, `when` = row.injectedAt, site = it, source = InjectionSiteRecord.Source.local) }
            }
            val server = serverIntakes.mapNotNull { intake ->
                InjectionSite.parse(intake.injectionSite)?.let {
                    val at = intake.takenAt ?: intake.scheduledFor
                    InjectionSiteRecord(id = "intake-${intake.id}", `when` = at, site = it, source = InjectionSiteRecord.Source.server)
                }
            }
            return (local + server).sortedByDescending { it.`when` }.take(historyLimit)
        }

    val lastUsedSite: InjectionSite?
        get() = mergedHistory.firstOrNull()?.site

    /** Null before the first one. */
    val suggestedNextSite: InjectionSite?
        get() = InjectionSiteRotation.suggestNext(recent = mergedHistory.map { it.site })

    override fun clearOnLogout() {
        localSites = emptyList()
        serverIntakes = emptyList()
        error = null
        notice = null
        isLoading = false
        isSaving = false
        refusedOffers = emptySet()
    }

    companion object {
        val disallowedSentence: String
            get() = localized("glp1.site.disallowed")
    }
}

data class InjectionSiteRecord(val id: String = UUID.randomUUID().toString(), val `when`: Instant, val site: InjectionSite, val source: Source) {
    /** One of the server cannot be deleted here. */
    enum class Source { local, server }
}

// inlined: replaceSite: stands in `write`
// inlined: serverSites: stands in `mergedHistory`
