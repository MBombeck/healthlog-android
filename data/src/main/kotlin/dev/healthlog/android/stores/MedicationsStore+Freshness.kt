package dev.healthlog.android.stores

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.healthlog.android.models.IntakeStatus
import dev.healthlog.android.models.ServerSyncStateDTO
import dev.healthlog.android.util.HLError
import dev.healthlog.android.util.UserDefaults
import java.time.Instant
import kotlinx.coroutines.Job

/** What the store keeps about the server's contract. */
internal class MedicationContractState(val capabilityDefaults: UserDefaults) {
    var loadedStamp: MedicationFreshnessStamp? = null
    var freshnessCheck: Job? = null

    /** Ends a hold the server never answers. */
    var doseHold: Job? = null

    /** The server's moment of the rows on screen. Null for stored ones. */
    var todayListAsOf: Instant? by mutableStateOf(null)

    /** The day of the account the rows of today were read for; null before the first list, see [hasListOfToday]. */
    var todayListDay: String? by mutableStateOf(null)

    /** A mark outran the answer for today, which was dropped. */
    var droppedTodayAnswer = false

    /** The last tap on "Taken" or "Skipped" that was carried out, see `repeatedTap`. */
    var lastQuickMark: QuickMark? = null

    /** Slots whose take was taken back on this device, see [reopenedSlots]. */
    var reopenedSlots: List<ReopenedSlot> by mutableStateOf(emptyList())

    /** When an extra dose was taken that waits to be sent, by medication. It settles no slot, so neither the list nor the ledger has it. */
    var waitingExtraTakes: List<Pair<String, Instant>> = emptyList()

    /** The writes that are being taken back, see [knownDoses]. */
    var undoingWriteKeys: Set<String> by mutableStateOf(emptySet())

    /** Why a dose was refused, while the list is read again because of it. A load that lands takes every other error away. */
    var refusal: HLError? = null
}

internal data class QuickMark(val medicationId: String, val intakeId: String, val status: IntakeStatus, val at: Instant)

/** A difference in any of them means that something changed. */
data class MedicationFreshnessStamp(
    val medicationsUpdatedAt: Instant?,
    val intakesUpdatedAt: Instant? = null,
    val intakesLive: Int? = null,
    val intakesTombstoned: Int? = null,
) {
    companion object {
        /** Null from an older server. */
        operator fun invoke(state: ServerSyncStateDTO): MedicationFreshnessStamp? {
            if (state.medications == null && state.intakes == null) return null
            return MedicationFreshnessStamp(
                medicationsUpdatedAt = state.medications?.lastUpdatedAt,
                intakesUpdatedAt = state.intakes?.lastUpdatedAt,
                intakesLive = state.intakes?.liveCount,
                intakesTombstoned = state.intakes?.tombstonedCount,
            )
        }
    }
}

internal fun MedicationsStore.Companion.freshnessNeedsReload(
    serverStamp: MedicationFreshnessStamp?,
    loadedStamp: MedicationFreshnessStamp?,
): Boolean = serverStamp != null && serverStamp != loadedStamp

internal fun MedicationsStore.resetFreshness() {
    contract.freshnessCheck?.cancel()
    contract.freshnessCheck = null
    contract.loadedStamp = null
    contract.lastQuickMark = null
    contract.refusal = null
}

/** Reads the medications again when the server has something newer. A failed reload is tried again by the next check. */
internal suspend fun MedicationsStore.reconcileFreshness(serverStamp: MedicationFreshnessStamp?) {
    // After midnight the same stamp still means another day.
    val isOfAnotherDay = serverStamp != null && hasListOfAnotherDay
    if (!isOfAnotherDay && !MedicationsStore.freshnessNeedsReload(serverStamp, contract.loadedStamp)) {
        if (serverStamp != null) noteDoseStateConfirmedBySync()
        return
    }
    val sessionLease = captureAuthenticatedSessionLease() ?: return
    val before = freshTodayIntakesDeliveries
    load(force = true)
    if (authenticatedEffectIsCurrent(sessionLease) && freshTodayIntakesDeliveries != before) contract.loadedStamp = serverStamp
}

// `checkMedicationFreshness`, `startMedicationFreshnessCheck` and `revalidateDoseStateOnOpen` of `AppContainer` stand beside it.
// inlined: dayBefore: in the store itself, the cards watch it
// omitted: doseDays, adoptedDoseDays: see MedicationsStore+TodayList.kt
// omitted: changeAwaitsList: a change is not held until the list is there, the reminders plan again with every list
