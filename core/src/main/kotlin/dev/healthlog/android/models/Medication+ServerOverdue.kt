package dev.healthlog.android.models

import dev.healthlog.android.util.timeIntervalSince
import java.time.Instant
import kotlin.math.abs

/**
 * Whether this slot is the one the server calls overdue. [tolerance] in
 * seconds finds the same slot in two answers, it is no judgement of its own.
 */
fun Medication.isServerFlaggedOverdueSlot(scheduledAt: Instant, tolerance: Double = 60.0): Boolean {
    if (!hasOpenOverdueDose || nextDueAt == null) return false
    return abs(scheduledAt.timeIntervalSince(nextDueAt)) <= tolerance
}
