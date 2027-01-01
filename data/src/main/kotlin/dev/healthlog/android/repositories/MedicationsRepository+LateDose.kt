package dev.healthlog.android.repositories

import dev.healthlog.android.models.MedicationDoseHistoryRow
import dev.healthlog.android.models.PaginatedIntakeEvent
import dev.healthlog.android.util.addingTimeInterval
import dev.healthlog.android.util.timeIntervalSince
import java.time.Instant
import kotlin.math.abs

/**
 * A dose that waited, while an extra one stands near it on the server. Perhaps the person entered it by hand
 * meanwhile, perhaps they took two. Nobody here can tell, so it is neither sent nor dropped, and counts as waiting.
 */
internal class DoseUnclear : Exception("an extra dose stands near one that waited") {
    companion object {
        /** In the row's note. */
        private const val note = "unclear: an extra dose stands near this one"

        fun isNoted(lastError: String?): Boolean = lastError?.endsWith(note) == true

        /** The mark of an unconfirmed send stays in front of it. */
        fun noteOn(lastError: String?): String =
            if (OutboxReplayService.unconfirmedSince(lastError) == null || isNoted(lastError)) lastError?.takeIf(::isNoted) ?: note else "$lastError $note"

        /** [lastError] once the question is answered. */
        fun without(lastError: String?): String? = if (isNoted(lastError)) lastError?.removeSuffix(note)?.trim()?.ifEmpty { null } else lastError
    }
}

/** Seconds. The person has had time to enter the dose somewhere else. */
private const val longWait = 12.0 * 60 * 60

internal fun OutboxReplayService.waitedLong(op: OutboxQueue.Operation): Boolean =
    op.resent?.byHand == true || op.attempts >= maxAttempts || clock().timeIntervalSince(op.createdAt) >= longWait

/**
 * Asked before a dose goes out that waited long. Answers its own row when it landed after all, throws
 * [MedicationAlreadyTaken] when somebody has answered its slot since and [DoseUnclear] when an extra dose may be the
 * same one. The history alone says which row is on a slot. It cannot be read: the dose waits on.
 */
internal suspend fun MedicationsRepository.lookAfterTheWait(
    medicationId: String,
    /** Null for a dose on none. */
    slot: Instant?,
    takenAt: Instant?,
    skipped: Boolean,
    writeKey: String,
    resent: ResentDose? = null,
): PaginatedIntakeEvent? {
    val around = slot ?: takenAt ?: return null
    currentRow(medicationId, around = around) { it.idempotencyKey == writeKey }?.let { return it }
    val taken = doseHistory(medicationId, from = around.addingTimeInterval(-2 * halfADay), to = around.addingTimeInterval(2 * halfADay)).rows
        .filter { row -> row.intake?.let { it.takenAt != null && !it.skipped && it.autoRecorded != true } == true }
    taken.firstOrNull { slot != null && !it.isAdHoc && abs(it.at.timeIntervalSince(slot)) < 60 }?.let {
        throw MedicationAlreadyTaken(takenAt = it.intake?.takenAt, source = it.intake?.source, slot = IntakeAnsweredSlot.Slot(it.at))
    }
    if (skipped || resent?.isConfirmed == true) return null
    val moments = listOfNotNull(slot, takenAt)
    fun MedicationDoseHistoryRow.isWithin(reach: Double) = intake?.takenAt?.let { at ->
        resent?.waitedWith.orEmpty().none { SeenIntake.isSameMoment(it, at) } && moments.any { abs(at.timeIntervalSince(it)) <= reach }
    } == true
    // Two doses taken as needed are often only hours apart. One that was entered again says nearly the same time.
    val isUnclear = if (slot == null) taken.any { it.isWithin(DoseTakeRule.dueLead) } else taken.any { it.isAdHoc && it.isWithin(halfADay) }
    if (isUnclear) throw DoseUnclear()
    return null
}
