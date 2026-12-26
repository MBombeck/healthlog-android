package dev.healthlog.android.screens.glp1

import dev.healthlog.android.models.InjectionSite
import dev.healthlog.android.models.SideEffectTaxonomy
import dev.healthlog.android.repositories.Glp1DoseChangeRepository
import dev.healthlog.android.util.HLClock
import dev.healthlog.android.util.limited
import dev.healthlog.android.util.prefixCharacters
import dev.healthlog.android.util.trimmingWhitespacesAndNewlines
import java.time.Instant
import java.util.UUID

/**
 * The journals of a GLP-1 medication on this phone. What goes in is kept
 * within its limits without a word: the pages let nobody enter anything else.
 */
class GLP1LocalRepository(
    private val store: GLP1LocalStore,
    /** Null keeps the journals on the phone. */
    val doseChangeServer: Glp1DoseChangeRepository? = null,
) {
    // MARK: - Titration

    suspend fun titrationSteps(medicationID: String): List<TitrationStepEntrySnapshot> = store.snapshotTitrationSteps(medicationID)

    suspend fun addTitrationStep(medicationID: String, effectiveFrom: Instant, doseMg: Double, note: String?): TitrationStepEntrySnapshot {
        val entry = TitrationStepEntrySnapshot(
            id = newID(), medicationID = medicationID, effectiveFrom = effectiveFrom, doseMg = clampDose(doseMg), note = sanitizeNote(note),
            createdAt = HLClock.now(),
        )
        store.insertTitrationStep(entry)
        return entry
    }

    suspend fun updateTitrationStep(id: String, effectiveFrom: Instant, doseMg: Double, note: String?) =
        store.updateTitrationStep(id = id, effectiveFrom = effectiveFrom, doseMg = clampDose(doseMg), note = sanitizeNote(note))

    suspend fun deleteTitrationStep(id: String) = store.deleteTitrationStep(id)

    /** It is never sent again. */
    suspend fun markTitrationStepUploaded(localID: String, serverID: String) = store.setTitrationServerID(localID, serverID)

    suspend fun deleteTitrationSteps(serverID: String) = store.deleteTitrationSteps(serverID)

    // MARK: - Side-effects

    suspend fun sideEffects(medicationID: String, sinceDays: Int = 90): List<SideEffectEntrySnapshot> = store.snapshotSideEffects(medicationID, sinceDays)

    suspend fun addSideEffect(medicationID: String, loggedAt: Instant, entry: String, severity: Int, note: String?): SideEffectEntrySnapshot {
        val row = SideEffectEntrySnapshot(
            id = newID(), medicationID = medicationID, loggedAt = loggedAt, kindRaw = entry, severity = severity.coerceIn(1, 5),
            note = sanitizeNote(note)?.limited(toUTF16 = SideEffectTaxonomy.noteLimit), createdAt = HLClock.now(),
        )
        store.insertSideEffect(row)
        return row
    }

    suspend fun deleteSideEffect(id: String) = store.deleteSideEffect(id)

    suspend fun setSideEffectServerID(localID: String, serverID: String) = store.setSideEffectServerID(localID, serverID)

    suspend fun sideEffectServerID(localID: String): String? = store.sideEffectServerID(localID)

    // MARK: - Pen inventory

    suspend fun pens(medicationID: String): List<PenInventoryEntrySnapshot> = store.snapshotPens(medicationID)

    suspend fun addPen(
        medicationID: String,
        manufacturer: String,
        doseStrength: String,
        dispensedAt: Instant,
        firstUsedAt: Instant?,
        notes: String?,
    ): PenInventoryEntrySnapshot {
        val entry = PenInventoryEntrySnapshot(
            id = newID(), medicationID = medicationID, manufacturer = manufacturer, doseStrength = doseStrength, dispensedAt = dispensedAt,
            firstUsedAt = firstUsedAt, notes = sanitizeNote(notes), createdAt = HLClock.now(),
        )
        store.insertPen(entry)
        return entry
    }

    suspend fun markPenFinished(id: String, finishedAt: Instant = HLClock.now()) = store.markPenFinished(id, finishedAt)

    suspend fun deletePen(id: String) = store.deletePen(id)

    suspend fun setPenServerID(localID: String, serverID: String) = store.setPenServerID(localID, serverID)

    suspend fun penServerID(localID: String): String? = store.penServerID(localID)

    suspend fun upsertPenFromServer(
        serverID: String,
        medicationID: String,
        manufacturer: String,
        doseStrength: String,
        dispensedAt: Instant,
        firstUsedAt: Instant?,
        finishedAt: Instant?,
        notes: String?,
    ) = store.upsertPenFromServer(
        serverID, medicationID, manufacturer, doseStrength, dispensedAt, firstUsedAt = firstUsedAt, finishedAt = finishedAt, notes = sanitizeNote(notes),
    )

    // MARK: - Injection sites

    suspend fun sites(medicationID: String, limit: Int = 32): List<InjectionSiteEntrySnapshot> = store.snapshotSites(medicationID, limit)

    suspend fun addSite(medicationID: String, injectedAt: Instant, site: InjectionSite, note: String?): InjectionSiteEntrySnapshot {
        val entry = InjectionSiteEntrySnapshot(
            id = newID(), medicationID = medicationID, injectedAt = injectedAt, siteRaw = site.rawValue, note = sanitizeNote(note),
            createdAt = HLClock.now(),
        )
        store.insertSite(entry)
        return entry
    }

    suspend fun deleteSite(id: String) = store.deleteSite(id)

    // MARK: - Cascade

    suspend fun deleteAllForMedication(medicationID: String) = store.deleteAllForMedication(medicationID)

    suspend fun deleteAll() = store.deleteAll()

    // MARK: - Internals

    private fun newID(): String = UUID.randomUUID().toString().uppercase()

    private fun clampDose(raw: Double): Double = maxOf(0.0, minOf(maxDoseMg, raw))

    private fun sanitizeNote(raw: String?): String? = raw?.trimmingWhitespacesAndNewlines()?.ifEmpty { null }?.prefixCharacters(maxNoteLength)

    companion object {
        const val maxNoteLength = 512

        /** Far above any label. It only stops a slip of the finger. */
        const val maxDoseMg = 100.0
    }
}

// MARK: - Site-rotation suggestion

/**
 * The place that was used least among the last eight. Of several, the one
 * furthest from the last. A habit that spares the skin, and no advice.
 */
object InjectionSiteRotation {
    const val defaultWindow = 8

    /** [recent] has the newest first. Null when nothing was recorded yet. */
    fun suggestNext(recent: List<InjectionSite>, window: Int = defaultWindow): InjectionSite? {
        // A place this app cannot name lies nowhere it could reason about.
        val bounded = recent.filter { it != InjectionSite.unknown }.take(maxOf(1, window))
        val mostRecent = bounded.firstOrNull() ?: return null
        val counts = InjectionSite.serverCases.associateWith { site -> bounded.count { it == site } }
        val minCount = counts.values.min()
        return counts.filterValues { it == minCount }.keys.maxBy { priority(it, distanceFrom = mostRecent) }
    }

    /** Higher is further away. */
    fun priority(site: InjectionSite, distanceFrom: InjectionSite): Int {
        if (site == distanceFrom) return 0
        val region = region(site) ?: return 0
        val otherRegion = region(distanceFrom) ?: return 0
        return when {
            region != otherRegion -> 3
            side(site) != side(distanceFrom) -> 2
            else -> 1
        }
    }

    enum class Region { abdomen, thigh, arm }

    enum class Side { left, right }

    fun region(site: InjectionSite): Region? = when (site) {
        InjectionSite.abdomenLeftUpper, InjectionSite.abdomenRightUpper, InjectionSite.abdomenLeftLower, InjectionSite.abdomenRightLower -> Region.abdomen
        InjectionSite.thighLeft, InjectionSite.thighRight -> Region.thigh
        InjectionSite.armLeft, InjectionSite.armRight -> Region.arm
        InjectionSite.unknown -> null
    }

    fun side(site: InjectionSite): Side? = when (site) {
        InjectionSite.abdomenLeftUpper, InjectionSite.abdomenLeftLower, InjectionSite.thighLeft, InjectionSite.armLeft -> Side.left
        InjectionSite.abdomenRightUpper, InjectionSite.abdomenRightLower, InjectionSite.thighRight, InjectionSite.armRight -> Side.right
        InjectionSite.unknown -> null
    }
}

// omitted: StoreState, storeState, makeWithRecovery, makeWithRecoveryTask, makeStoreWithRecovery: GLP1LocalStore opens its file with the first read
