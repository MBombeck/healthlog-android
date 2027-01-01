package dev.healthlog.android.stores

import dev.healthlog.android.models.IntakeStatus
import dev.healthlog.android.stores.MedicationsStore.IntakeMarkUndo
import dev.healthlog.android.stores.MedicationsStore.WriteOutcome
import dev.healthlog.android.util.HLClock
import dev.healthlog.android.util.localized
import java.time.Instant
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope

/** What became of "take all due doses": how many are noted, also those that still wait, and how many failed. */
data class BatchIntakeOutcome(val confirmed: Int, val failed: Int) {
    val total: Int get() = confirmed + failed
    val allConfirmed: Boolean get() = failed == 0 && confirmed > 0
}

/**
 * Marks each of the doses as taken, each the way a tap on it goes. All are
 * stored before the first answer: one after the other, the last would be gone
 * with an app that ends meanwhile, as on iOS. What failed is counted, never kept quiet. One undo for all of
 * them, instead of a hint for each of which only the last could be taken back.
 */
suspend fun MedicationsStore.markAllDueQuick(intakeIds: List<String>, now: Instant = HLClock.now()): BatchIntakeOutcome {
    val sessionLease = captureAuthenticatedSessionLease() ?: return BatchIntakeOutcome(confirmed = 0, failed = intakeIds.size)
    var confirmed = 0
    var failed = 0
    val undos = mutableListOf<IntakeMarkUndo>()
    val marks = coroutineScope {
        intakeIds.map { async { markIntakeQuickReturningUndo(intakeId = it, status = IntakeStatus.taken, now = now) } }.awaitAll()
    }
    for ((outcome, undo) in marks) {
        when (outcome) {
            is WriteOutcome.Success, is WriteOutcome.Queued -> {
                confirmed += 1
                undo?.let { undos += it }
            }
            is WriteOutcome.Failed -> failed += 1
        }
    }
    if (undos.isNotEmpty() && authenticatedEffectIsCurrent(sessionLease)) {
        undoCoordinator?.enqueue(message = MedicationsStore.batchUndoMessage(count = undos.size)) {
            if (sessionLease.isCurrent()) undoBatch(undos)
        }
    }
    return BatchIntakeOutcome(confirmed = confirmed, failed = failed)
}

/** "3 intakes recorded". */
internal fun MedicationsStore.Companion.batchUndoMessage(count: Int): String = localized("med.take_all.recorded", count)

/** Takes them all back, the newest first, each by its own way back. */
internal suspend fun MedicationsStore.undoBatch(undos: List<IntakeMarkUndo>) {
    for (undo in undos.reversed()) undoIntakeMark(undo)
}
