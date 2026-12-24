package dev.healthlog.android.repositories

import dev.healthlog.android.models.MedicationListLayout
import dev.healthlog.android.models.MedicationListLayoutPatch
import dev.healthlog.android.services.APIRequest
import dev.healthlog.android.util.HLClock
import dev.healthlog.android.util.timeIntervalSince
import dev.healthlog.android.util.value
import java.time.Instant
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.withContext

/**
 * The saved order. Whoever asks treats a failure as "none". One that came less than a minute ago answers as well: a start
 * loads the list several times within seconds, and the server itself keeps this answer longer than that.
 */
suspend fun MedicationsRepository.listLayout(): MedicationListLayout = withContext(isolation) {
    val held = listLayoutHeld
    if (held != null && HLClock.now().timeIntervalSince(held.at) < MedicationsRepository.listLayoutFreshFor) return@withContext held.layout
    // The page and the check of the doses begin at once; the second waits for the first.
    listLayoutInFlight?.let { return@withContext it.value() }
    val task = CoroutineScope(SupervisorJob() + isolation).async { readListLayout() }
    listLayoutInFlight = task
    try {
        task.value()
    } finally {
        listLayoutInFlight = null
    }
}

/** Seconds a layout that came answers the next one who asks. */
internal val MedicationsRepository.Companion.listLayoutFreshFor: Double
    get() = 60.0

/** Always asks: after a conflict only a read that began later knows the new state. */
private suspend fun MedicationsRepository.readListLayout(): MedicationListLayout =
    api.send(APIRequest.get<MedicationListLayout>("/api/medications/layout")).also { holdListLayout(it) }

private fun MedicationsRepository.holdListLayout(layout: MedicationListLayout) {
    listLayoutToken = layout.updatedAt
    listLayoutHeld = HeldListLayout(layout, HLClock.now())
}

/** A tuple in Swift. */
internal class HeldListLayout(val layout: MedicationListLayout, val at: Instant)

/** Names the state the change was made from, so it never overwrites one of another device unseen. */
suspend fun MedicationsRepository.updateListLayout(patch: MedicationListLayoutPatch): MedicationListLayout = withOptimisticConflictRetry(
    conflictCode = OptimisticConflictCode.medicationLayout,
    token = listLayoutToken,
    write = { token ->
        api.send(APIRequest.put<MedicationListLayout, _>("/api/medications/layout", OptimisticWriteBody(patch, baseUpdatedAt = token)))
            .also { holdListLayout(it) }
    },
    // The change still stands against the newer state, only the token moves.
    reread = { readListLayout().updatedAt },
)

// omitted: currentListLayoutToken: listLayoutToken can be read by itself
