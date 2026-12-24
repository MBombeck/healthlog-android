package dev.healthlog.android.screens.glp1

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.healthlog.android.models.InventorySanity
import dev.healthlog.android.models.MedicationContainerType
import dev.healthlog.android.models.MedicationInventoryCreate
import dev.healthlog.android.models.MedicationInventoryItemDTO
import dev.healthlog.android.models.MedicationInventoryPatch
import dev.healthlog.android.models.records.RecordPatchField
import dev.healthlog.android.repositories.MedicationTherapyLogRepository
import dev.healthlog.android.services.HLLog
import dev.healthlog.android.stores.LogoutClearable
import dev.healthlog.android.stores.asHLError
import dev.healthlog.android.util.HLClock
import dev.healthlog.android.util.HLError
import dev.healthlog.android.util.trimmingWhitespacesAndNewlines
import dev.healthlog.android.util.tryOrNull
import java.time.Instant
import kotlinx.coroutines.CancellationException

/**
 * The pens of a medication. They stand on the phone first and are written to
 * the server as well, where the stock is counted. Null for [serverRepo] keeps
 * them here.
 */
class PenInventoryStore(
    val medicationID: String,
    private val repo: GLP1LocalRepository,
    private val serverRepo: MedicationTherapyLogRepository? = null,
) : LogoutClearable {
    var pens: List<PenInventoryEntrySnapshot> by mutableStateOf(emptyList())
        private set
    var error: HLError? by mutableStateOf(null)
        private set
    var isLoading by mutableStateOf(false)
        private set

    suspend fun load() {
        isLoading = true
        error = null
        try {
            pens = repo.pens(medicationID = medicationID)
            // Without a connection the ones of the phone stand.
            tryOrNull { serverRepo?.inventory(medicationID = medicationID) }?.let { backfill(from = it) }
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (failure: Exception) {
            error = failure.asHLError()
        } finally {
            isLoading = false
        }
    }

    /**
     * Null once the pen is on the phone, else what went wrong, so the sheet can
     * stay open. A pen the server refuses is taken off the phone again: it would
     * never get there, and saving it once more would write it twice.
     */
    suspend fun add(manufacturer: String, doseStrength: String, dispensedAt: Instant, firstUsedAt: Instant?, notes: String?): HLError? {
        val inserted = try {
            repo.addPen(medicationID, manufacturer, doseStrength, dispensedAt, firstUsedAt = firstUsedAt, notes = notes)
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (failure: Exception) {
            return failure.asHLError()
        }
        if (serverRepo != null) {
            val body = MedicationInventoryCreate(
                unitsTotal = defaultDosesPerPen,
                containerType = MedicationContainerType.pen,
                manufacturer = manufacturer,
                doseStrength = doseStrength,
                purchasedAt = dispensedAt,
                notes = notes,
            )
            try {
                val created = serverRepo.createInventoryItem(medicationID = medicationID, body = body)
                tryOrNull { repo.setPenServerID(localID = inserted.id, serverID = created.id) }
                if (firstUsedAt != null) syncFirstUse(serverRepo, itemID = created.id, firstUsedAt = firstUsedAt)
            } catch (cancellation: CancellationException) {
                throw cancellation
            } catch (failure: Exception) {
                val mapped = failure.asHLError()
                if (isFinalRejection(mapped) && !mapped.shouldPersistToOutbox) {
                    tryOrNull { repo.deletePen(id = inserted.id) }
                    return mapped
                }
                // No refusal of what was entered: the pen stays, and the page says what happened.
                if (!mapped.shouldPersistToOutbox) error = mapped
            }
        }
        pens = (pens + inserted).sortedByDescending { it.dispensedAt }
        return null
    }

    /** The pen is saved either way. Without this the server would count from the wrong day. */
    private suspend fun syncFirstUse(serverRepo: MedicationTherapyLogRepository, itemID: String, firstUsedAt: Instant) {
        try {
            val patch = MedicationInventoryPatch(markAsFirstUseAt = RecordPatchField.Set(firstUsedAt))
            serverRepo.updateInventoryItem(medicationID = medicationID, itemID = itemID, patch = patch)
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (failure: Exception) {
            val mapped = failure.asHLError()
            if (mapped.shouldPersistToOutbox) return
            HLLog.ui.error("Pen first-use sync failed: ${mapped.logLabel}")
            error = mapped
        }
    }

    suspend fun markFinished(id: String): Boolean = change {
        val serverID = tryOrNull { repo.penServerID(localID = id) }
        repo.markPenFinished(id = id)
        pens = repo.pens(medicationID = medicationID)
        if (serverRepo != null && serverID != null) {
            orQueued { serverRepo.updateInventoryItem(medicationID, itemID = serverID, patch = MedicationInventoryPatch(markAsUsedUp = true)) }
        }
    }

    suspend fun delete(id: String): Boolean = change {
        val serverID = tryOrNull { repo.penServerID(localID = id) }
        repo.deletePen(id = id)
        pens = pens.filter { it.id != id }
        if (serverRepo != null && serverID != null) orQueued { serverRepo.deleteInventoryItem(medicationID, itemID = serverID) }
    }

    /** False with [error] for the page. */
    private suspend fun change(body: suspend () -> Unit): Boolean {
        error = null
        return try {
            body()
            true
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (failure: Exception) {
            error = failure.asHLError()
            false
        }
    }

    // MARK: - Server back-fill

    /** A pen that was opened or used up on the web is the same pen here. */
    private suspend fun backfill(from: List<MedicationInventoryItemDTO>) {
        var changed = false
        for (row in from) {
            val detail = penDetail(from = row) ?: continue
            val dispensedAt = InventorySanity.validDate(row.purchasedAt) ?: InventorySanity.validDate(row.createdAt)
                ?: InventorySanity.validDate(row.firstUseAt) ?: HLClock.now()
            val written = tryOrNull {
                repo.upsertPenFromServer(
                    serverID = row.id,
                    medicationID = medicationID,
                    manufacturer = detail.manufacturer,
                    doseStrength = detail.doseStrength,
                    dispensedAt = dispensedAt,
                    firstUsedAt = InventorySanity.validDate(row.firstUseAt),
                    finishedAt = if (row.state == "USED_UP") InventorySanity.validDate(row.updatedAt) ?: HLClock.now() else null,
                    notes = row.notes,
                )
            }
            if (written != null) changed = true
        }
        if (changed) tryOrNull { repo.pens(medicationID = medicationID) }?.let { pens = it }
    }

    // MARK: - Derived data

    val activePen: PenInventoryEntrySnapshot?
        get() = pens.firstOrNull { it.isActive }

    val unopenedCount: Int
        get() = pens.count { !it.isActive && !it.isFinished }

    val finishedPens: List<PenInventoryEntrySnapshot>
        get() = pens.filter { it.isFinished }

    override fun clearOnLogout() {
        pens = emptyList()
        error = null
        isLoading = false
    }

    data class PenDetail(val manufacturer: String, val doseStrength: String)

    companion object {
        /** The page asks for no number. A weekly pen has four. */
        private const val defaultDosesPerPen = 4.0

        /** The server read what was entered and refused it for good. */
        fun isFinalRejection(error: Throwable): Boolean = error is HLError.Server && (error.status == 400 || error.status == 422)

        /** Null for a container that is no pen. A blank card would be made up. */
        fun penDetail(from: MedicationInventoryItemDTO): PenDetail? {
            val manufacturer = from.manufacturer?.trimmingWhitespacesAndNewlines().orEmpty()
            val doseStrength = from.doseStrength?.trimmingWhitespacesAndNewlines().orEmpty()
            return if (manufacturer.isEmpty() && doseStrength.isEmpty()) null else PenDetail(manufacturer, doseStrength)
        }
    }
}

/** A write that waits in the outbox is as good as done. */
internal suspend fun orQueued(write: suspend () -> Unit) {
    try {
        write()
    } catch (error: HLError) {
        if (!error.shouldPersistToOutbox) throw error
    }
}

// inlined: hlError: `asHLError`
// inlined: mergeSortedDescending: stands in `add`
