package dev.healthlog.android.repositories

import dev.healthlog.android.models.MedicationDoseHistoryRow
import dev.healthlog.android.models.PaginatedIntakeEvent
import dev.healthlog.android.stores.MedicationsStore
import dev.healthlog.android.stores.repeatedDose
import dev.healthlog.android.util.addingTimeInterval
import dev.healthlog.android.util.timeIntervalSince
import dev.healthlog.android.widgetshared.ResolvedDose
import java.time.Instant
import java.time.temporal.ChronoUnit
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
    currentRow(medicationId, around = slot ?: takenAt ?: return null) { it.idempotencyKey == writeKey }?.let { return it }
    // A dose of a plan that counts from the last one may be days late.
    val around = listOfNotNull(slot, takenAt)
    val history = doseHistory(medicationId, from = around.min().addingTimeInterval(-2 * halfADay), to = around.max().addingTimeInterval(2 * halfADay))
    val rows = history.rows
    val taken = rows.filter { row -> row.intake?.let { it.takenAt != null && !it.skipped && it.autoRecorded != true } == true }
    taken.firstOrNull { slot != null && !it.isAdHoc && abs(it.at.timeIntervalSince(slot)) < 60 }?.let {
        throw MedicationAlreadyTaken(takenAt = it.intake?.takenAt, source = it.intake?.source, slot = IntakeAnsweredSlot.Slot(it.at))
    }
    if (skipped || resent?.isConfirmed == true) return null
    // A card names the moment of the tap where there is no slot. A plan knows whole minutes only: a take entered by hand
    // for 12:00 may name the slot of 12:00 to the millisecond. Without a plan there is none to name.
    val mayBePlanned = history.hasExpectedSlots != false && slot == slot?.truncatedTo(ChronoUnit.MINUTES)
    val isOnNone = slot == null || (slot == takenAt && !mayBePlanned && rows.none { !it.isAdHoc && abs(it.at.timeIntervalSince(slot)) < 60 })
    if (isOnNone && takenAt != null) {
        // The rule of the server, said here for one that does not have it yet: without a slot less than a minute apart is one dose.
        taken.firstNotNullOfOrNull { row -> row.intake?.takeIf { row.isAdHoc && abs(checkNotNull(it.takenAt).timeIntervalSince(takenAt)) < MedicationsStore.repeatedDose } }
            ?.let { throw MedicationAlreadyTaken(takenAt = it.takenAt, source = it.source, slot = IntakeAnsweredSlot.NoSlot) }
    }
    // What this phone wrote itself was on its page when the dose was entered, so that one is no question, see `waitedWith`.
    val own = if (isOnNone) ownTakes(medicationId, resent) else resent?.waitedWith.orEmpty()
    fun MedicationDoseHistoryRow.isWithin(reach: Double) = intake?.takenAt?.let { at ->
        own.none { SeenIntake.isSameMoment(it, at) } && around.any { abs(at.timeIntervalSince(it)) <= reach }
    } == true
    // Two doses taken as needed are often only hours apart. One that was entered again says nearly the same time.
    // The server may file a dose of a plan that counts from the last one at the time it was taken. The slot is on no row then.
    val isSlotGone = rows.none { !it.isAdHoc && abs(it.at.timeIntervalSince(around.first())) < 60 }
    val isUnclear = if (isOnNone) taken.any { it.isWithin(DoseTakeRule.dueLead) } else taken.any { (it.isAdHoc || isSlotGone) && it.isWithin(halfADay) }
    if (isUnclear) throw DoseUnclear()
    return null
}

/** When the doses were taken that this phone wrote itself. */
internal fun MedicationsRepository.ownTakes(medicationId: String, resent: ResentDose?): List<Instant> = resent?.waitedWith.orEmpty() +
    ownDoseLedger.notes().filter { it.medicationId == medicationId && it.origin == ResolvedDose.ownWriteOrigin }.mapNotNull { it.takenAt }
