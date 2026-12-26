package dev.healthlog.android.screens.glp1

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.healthlog.android.models.MedicationSideEffectCreate
import dev.healthlog.android.models.MedicationSideEffectDTO
import dev.healthlog.android.models.SideEffectTaxonomy
import dev.healthlog.android.repositories.MedicationTherapyLogRepository
import dev.healthlog.android.stores.LogoutClearable
import dev.healthlog.android.stores.asHLError
import dev.healthlog.android.util.Calendar
import dev.healthlog.android.util.HLClock
import dev.healthlog.android.util.HLError
import dev.healthlog.android.util.timeIntervalSince
import dev.healthlog.android.util.tryOrNull
import java.time.Instant
import kotlin.math.abs
import kotlinx.coroutines.CancellationException

/** The logbook of side effects. On the phone first, and on the server as well. Null for [serverRepo] keeps it here. */
class SideEffectsLogbookStore(
    val medicationID: String,
    private val repo: GLP1LocalRepository,
    private val serverRepo: MedicationTherapyLogRepository? = null,
    private val windowDays: Int = 90,
) : LogoutClearable {
    /** The newest first. */
    var entries: List<SideEffectEntrySnapshot> by mutableStateOf(emptyList())
        private set
    /** What the server offers to log for this medication; null before it has said so. */
    var taxonomy: SideEffectTaxonomy? by mutableStateOf(null)
        private set
    var error: HLError? by mutableStateOf(null)
        private set
    var isLoading by mutableStateOf(false)
        private set

    suspend fun load() {
        isLoading = true
        error = null
        try {
            entries = repo.sideEffects(medicationID = medicationID, sinceDays = windowDays)
            if (serverRepo != null) {
                if (taxonomy == null) taxonomy = serverRepo.rememberedTaxonomy(medicationID)
                val remote = serverRepo.sideEffectList(medicationID = medicationID, sinceDays = windowDays)
                taxonomy = remote.taxonomy
                entries = reconcile(loaded = entries, remote = remote.items)
            }
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (failure: Exception) {
            error = failure.asHLError()
        } finally {
            isLoading = false
        }
    }

    /**
     * Null once it is on the phone, else what went wrong, so the sheet can stay
     * open. An entry the server refuses is taken off the phone again: it would
     * never get there, and saving it once more would write it twice.
     */
    suspend fun log(loggedAt: Instant, entry: String, severity: Int, note: String?): HLError? {
        val inserted = try {
            repo.addSideEffect(medicationID = medicationID, loggedAt = loggedAt, entry = entry, severity = severity, note = note)
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (failure: Exception) {
            return failure.asHLError()
        }
        if (serverRepo != null) {
            val body = MedicationSideEffectCreate(entry = entry, severity = severity, occurredAt = loggedAt, notes = inserted.note)
            try {
                val created = serverRepo.createSideEffect(medicationID = medicationID, body = body)
                tryOrNull { repo.setSideEffectServerID(localID = inserted.id, serverID = created.id) }
            } catch (cancellation: CancellationException) {
                throw cancellation
            } catch (failure: Exception) {
                val mapped = failure.asHLError()
                if (PenInventoryStore.isFinalRejection(mapped) && !mapped.shouldPersistToOutbox) {
                    tryOrNull { repo.deleteSideEffect(id = inserted.id) }
                    return mapped
                }
                // No refusal of what was entered: it stays, and the page says what happened.
                if (!mapped.shouldPersistToOutbox) error = mapped
            }
        }
        entries = (entries + inserted).sortedByDescending { it.loggedAt }
        return null
    }

    suspend fun delete(id: String): Boolean {
        error = null
        return try {
            // Before the row goes, and with it what it is called there.
            val removed = entries.firstOrNull { it.id == id }
            val serverID = serverID(ofEntry = id, loaded = removed)
            repo.deleteSideEffect(id = id)
            entries = entries.filter { it.id != id }
            if (serverRepo != null && serverID != null) {
                try {
                    orQueued { serverRepo.deleteSideEffect(medicationID = medicationID, logID = serverID) }
                } catch (cancellation: CancellationException) {
                    throw cancellation
                } catch (failure: Exception) {
                    // Another phone was first: what was asked for is done.
                    if ((failure as? HLError.Server)?.refuses(404) != true) {
                        // The server still has it: gone from the list it would only come back with the next load.
                        removed?.let { entries = (entries + it).sortedByDescending { row -> row.loggedAt } }
                        throw failure
                    }
                }
            }
            true
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (failure: Exception) {
            error = failure.asHLError()
            false
        }
    }

    /**
     * The server's id of an entry about to be deleted: the one kept with its row
     * on the phone, else that of the loaded row (one from the web is only in
     * memory). An entry logged without a connection has neither: while it waits
     * it is taken back, afterwards the server is asked for it.
     */
    private suspend fun serverID(ofEntry: String, loaded: SideEffectEntrySnapshot?): String? {
        tryOrNull { repo.sideEffectServerID(localID = ofEntry) }?.let { return it }
        loaded?.serverID?.let { return it }
        val entry = loaded?.serverEntry
        if (serverRepo == null || loaded == null || entry == null) return null
        val withdrawn = serverRepo.withdrawSideEffect(
            medicationID = medicationID, entry = entry, severity = loaded.likertSeverity, occurredAt = loaded.loggedAt,
        )
        if (withdrawn) return null
        val known = entries.mapNotNull { it.serverID }.toSet()
        val remote = tryOrNull { serverRepo.sideEffects(medicationID = medicationID, sinceDays = windowDays) }
        return remote?.firstOrNull { it.id !in known && isSame(it, `as` = loaded) }?.id
    }

    /** The server's copy of an entry this phone logged: same symptom, same severity, same time (the wire keeps whole seconds). */
    private fun isSame(row: MedicationSideEffectDTO, `as`: SideEffectEntrySnapshot): Boolean =
        row.entry == `as`.serverEntry && row.severity.coerceIn(1, 5) == `as`.likertSeverity &&
            abs(row.occurredAt.timeIntervalSince(`as`.loggedAt)) < 1

    /** What only the server has comes along, written on the web or on another phone. One of ours that landed later learns its id there. */
    private suspend fun reconcile(loaded: List<SideEffectEntrySnapshot>, remote: List<MedicationSideEffectDTO>): List<SideEffectEntrySnapshot> {
        val known = loaded.mapNotNull { it.serverID }.toMutableSet()
        val local = loaded.map { entry ->
            val row = if (entry.serverID != null) null else remote.firstOrNull { it.id !in known && isSame(it, `as` = entry) }
            if (row == null) return@map entry
            known += row.id
            tryOrNull { repo.setSideEffectServerID(localID = entry.id, serverID = row.id) }
            entry.mirrored(`as` = row.id)
        }
        val added = remote.filter { it.id !in known }.map { row ->
            SideEffectEntrySnapshot(
                id = row.id,
                medicationID = medicationID,
                loggedAt = row.occurredAt,
                // As sent: one this app cannot map is shown under the name of the server.
                kindRaw = row.entry,
                severity = row.severity.coerceIn(1, 5),
                note = row.notes,
                createdAt = row.createdAt ?: row.occurredAt,
                serverID = row.id,
                entryLabel = row.entryLabel,
                noteUnreadable = row.notesUnreadable == true,
            )
        }
        return (local + added).sortedByDescending { it.loggedAt }
    }

    // MARK: - Derived data

    data class SummaryRow(val kind: SideEffectKind, val count: Int, val weight: Int) {
        val id: SideEffectKind
            get() = kind
    }

    data class DayGroup(val day: Instant, val rows: List<SideEffectEntrySnapshot>) {
        val id: Instant
            get() = day
    }

    /** By weight: one severe entry stands above three mild ones. What the app cannot name, and two different things noted as "other", stand in the list only. */
    val summaryByKind: List<SummaryRow>
        get() = entries.filter { it.kind != null && it.kind != SideEffectKind.unknown && it.kind != SideEffectKind.other }.groupBy { it.kind }
            .mapNotNull { (kind, rows) -> kind?.let { SummaryRow(kind = it, count = rows.size, weight = rows.sumOf { row -> row.likertSeverity }) } }
            .sortedByDescending { it.weight }

    val entriesByDay: List<DayGroup>
        get() {
            val calendar = Calendar(HLClock.zone())
            return entries.groupBy { calendar.startOfDay(it.loggedAt) }
                .map { (day, rows) -> DayGroup(day = day, rows = rows.sortedByDescending { it.loggedAt }) }
                .sortedByDescending { it.day }
        }

    override fun clearOnLogout() {
        entries = emptyList()
        taxonomy = null
        error = null
        isLoading = false
    }
}
// inlined: label: SideEffectsLogbookSection.label, beside the names of the entries
// inlined: mergeSortedDescending: stands in `log`
