package dev.healthlog.android.screens.glp1

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.healthlog.android.models.MedicationSideEffectCreate
import dev.healthlog.android.models.MedicationSideEffectDTO
import dev.healthlog.android.repositories.MedicationTherapyLogRepository
import dev.healthlog.android.stores.LogoutClearable
import dev.healthlog.android.stores.asHLError
import dev.healthlog.android.util.Calendar
import dev.healthlog.android.util.HLClock
import dev.healthlog.android.util.HLError
import dev.healthlog.android.util.tryOrNull
import java.time.Instant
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
                entries = reconcile(local = entries, remote = serverRepo.sideEffects(medicationID = medicationID, sinceDays = windowDays))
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
    suspend fun log(loggedAt: Instant, kind: SideEffectKind, severity: Int, note: String?): HLError? {
        val inserted = try {
            repo.addSideEffect(medicationID = medicationID, loggedAt = loggedAt, kind = kind, severity = severity, note = note)
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (failure: Exception) {
            return failure.asHLError()
        }
        val entry = kind.serverEntry
        if (serverRepo != null && entry != null) {
            val body = MedicationSideEffectCreate(entry = entry, severity = severity, occurredAt = loggedAt, notes = note)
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
            val serverID = tryOrNull { repo.sideEffectServerID(localID = id) }
            repo.deleteSideEffect(id = id)
            entries = entries.filter { it.id != id }
            if (serverRepo != null && serverID != null) orQueued { serverRepo.deleteSideEffect(medicationID = medicationID, logID = serverID) }
            true
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (failure: Exception) {
            error = failure.asHLError()
            false
        }
    }

    /** What only the server has comes along, written on the web or on another phone. */
    private fun reconcile(local: List<SideEffectEntrySnapshot>, remote: List<MedicationSideEffectDTO>): List<SideEffectEntrySnapshot> {
        val known = local.mapNotNull { it.serverID }.toSet()
        val added = remote.filter { it.id !in known }.map { row ->
            SideEffectEntrySnapshot(
                id = row.id,
                medicationID = medicationID,
                loggedAt = row.occurredAt,
                kindRaw = SideEffectKind.from(serverEntry = row.entry).rawValue,
                severity = row.severity.coerceIn(1, 5),
                note = row.notes,
                createdAt = row.createdAt ?: row.occurredAt,
                serverID = row.id,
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

    /** By weight: one severe entry stands above three mild ones. What the app cannot name is no symptom and stands in the list only. */
    val summaryByKind: List<SummaryRow>
        get() = entries.filter { it.kind != null && it.kind != SideEffectKind.unknown }.groupBy { it.kind }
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
        error = null
        isLoading = false
    }
}
// inlined: mergeSortedDescending: stands in `log`
