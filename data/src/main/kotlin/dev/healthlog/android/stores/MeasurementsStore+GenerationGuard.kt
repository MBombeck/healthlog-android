package dev.healthlog.android.stores

import dev.healthlog.android.models.Measurement
import dev.healthlog.android.util.HLClock

/** At the head of every change that shows at once. */
internal fun MeasurementsStore.bumpMutationGeneration() {
    mutationGeneration += 1
}

/** The server has it, and the next read will know of it. */
internal fun MeasurementsStore.noteWriteSettled() {
    settledWrites += 1
}

/** A form that writes past the store has corrected a reading, and the server has it. */
fun MeasurementsStore.noteCorrectionSettled() {
    bumpMutationGeneration()
    noteWriteSettled()
}

/** False when a change came in between. */
internal fun MeasurementsStore.applyCachedRecent(value: List<Measurement>, loadGeneration: Long): Boolean = apply(value, loadGeneration, isStale = true)

internal fun MeasurementsStore.applyFreshRecent(value: List<Measurement>, loadGeneration: Long): Boolean = apply(value, loadGeneration, isStale = false)

private fun MeasurementsStore.apply(value: List<Measurement>, loadGeneration: Long, isStale: Boolean): Boolean {
    if (mutationGeneration != loadGeneration) return false
    recent = value
    isShowingStaleCache = isStale
    lastUpdatedAt = HLClock.now()
    return true
}
// omitted: currentMutationGeneration: `mutationGeneration`
