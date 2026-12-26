package dev.healthlog.android.stores

import dev.healthlog.android.models.IntakeStatus
import dev.healthlog.android.models.MedicationIntake
import dev.healthlog.android.repositories.MedicationAlreadyTaken
import dev.healthlog.android.repositories.MedicationsRepository
import dev.healthlog.android.repositories.OwnDoseWrite
import dev.healthlog.android.repositories.noteTakeHeld
import dev.healthlog.android.stores.MedicationsStore.IntakeTakenBack
import dev.healthlog.android.util.HLClock
import dev.healthlog.android.util.timeIntervalSince
import dev.healthlog.android.widgetshared.ResolvedDoseLedger
import java.time.Instant

// A dose marked in the history, and a mark that was never saved: both change
// what the pages and the reminders may name.

/** A dose the person marked as taken or skipped in the history. */
internal data class EditedDose(
    val medicationId: String,
    val eventId: String,
    val slotAt: Instant,
    val status: IntakeStatus,
    val takenAt: Instant?,
) {
    companion object {
        /** Null for a patch that marks nothing (a corrected time, a pin). */
        fun of(medicationId: String, eventId: String, slotAt: Instant, patch: MedicationsRepository.IntakePatch): EditedDose? {
            val skipped = patch.skipped ?: return null
            return EditedDose(
                medicationId = medicationId,
                eventId = eventId,
                slotAt = slotAt,
                status = if (skipped) IntakeStatus.skipped else IntakeStatus.taken,
                takenAt = (patch.takenAt as? MedicationsRepository.PatchField.Value)?.value,
            )
        }
    }
}

/** The mark landed, or waits in the outbox. Its slot is noted like every other write of this phone, and given up with it. */
internal fun MedicationsStore.settleEdited(dose: EditedDose, writeKey: String, awaitsUpload: Boolean) {
    // Only what a surface could still name: an old entry changes nothing.
    if (HLClock.now().timeIntervalSince(dose.slotAt) > ResolvedDoseLedger.maxAge) return
    val row = MedicationIntake(id = dose.eventId, medicationId = dose.medicationId, scheduledAt = dose.slotAt, status = dose.status)
    noteOwnMark(row, status = dose.status, takenAt = dose.takenAt ?: HLClock.now(), writeKey = writeKey, awaitsUpload = awaitsUpload)
    onIntakesDidChange?.invoke()
}

/** The mark was refused. With a dose there ([already]) the slot is done, so no surface goes on offering it. */
internal suspend fun MedicationsStore.settleRefusedEdit(dose: EditedDose?, original: MedicationIntake?, already: MedicationAlreadyTaken?) {
    if (already == null) return restoreIntakeSnapshot(original)
    if (original != null) settleRefusedMark(original.id, original, already) else readTodayAfterRefusal()
    if (dose == null || HLClock.now().timeIntervalSince(dose.slotAt) > ResolvedDoseLedger.maxAge) return
    repo.noteTakeHeld(already, medicationId = dose.medicationId, slotAt = dose.slotAt)
}

/** The same as [settleMoved] for an edit that waited in the outbox: what the server answers then counts like an answer that came at once. */
internal fun MedicationsStore.settleReplayedEdit(eventId: String, updated: MedicationIntake, slotBefore: Instant?) {
    val known = todayIntakes.firstOrNull { it.id == eventId }
    if (known != null) {
        // An answer read before does not know it.
        bumpMutationGeneration()
        todayIntakes = todayIntakes.map { if (it.id == eventId) updated else it }
    }
    settleMoved(updated, from = slotBefore ?: known?.slot ?: return)
}

/**
 * **A corrected time or a released pin moved the dose to another slot.** The
 * server says so with the row it answers. The slot it left is open again, so
 * nothing here goes on calling it done. Today is read again, for another dose
 * may be on the slot it left. One that stays where it was changes nothing.
 */
internal fun MedicationsStore.settleMoved(updated: MedicationIntake, from: Instant) {
    if (updated.isDose(of = updated.medicationId, at = from)) return
    forgetTake(IntakeTakenBack(medicationId = updated.medicationId), slotAt = from)
    onIntakesDidChange?.invoke()
    readTodayAfterDelete()
}

/** A skip that waited was refused, and the ledger holds the dose it was refused for: a row that still says skipped shows the dose at once. */
internal fun MedicationsStore.showHeldTake(dose: OwnDoseWrite.Dose) {
    if (!dose.taken || todayIntakes.none { it.status == IntakeStatus.skipped }) return
    val entries = resolvedDoseLedger.read().filter { !it.isAwaitingUpload }
    showRestored { row ->
        val take = if (row.status == IntakeStatus.skipped && dose.slots.any { row.isDose(of = dose.medicationId, at = it) }) {
            entries.lastOrNull { it.isSameSlot(medicationId = row.medicationId, slotAt = row.slot) }
        } else {
            null
        }
        if (take?.wasTaken != true) row else MedicationsStore.alreadyTakenRow(row, MedicationAlreadyTaken(takenAt = take.takenAt, source = take.source))
    }
}

/**
 * The outbox gave a mark up: it was never saved, and its row must not go on
 * saying so until a reload that may fail. An open dose is open again. One whose
 * take was to become a skip shows that take again.
 */
internal fun MedicationsStore.reopenGivenUp(dose: OwnDoseWrite.Dose, replacedTake: MedicationAlreadyTaken? = null) {
    val given = if (dose.taken) IntakeStatus.taken else IntakeStatus.skipped
    showRestored { row ->
        val isThisWrite = row.status == given && dose.slots.any { row.isDose(of = dose.medicationId, at = it) } &&
            // A dose the server named from elsewhere is not this write's.
            (!dose.taken || row.takenVia == null || row.takenVia == "ANDROID")
        when {
            !isThisWrite -> row
            replacedTake != null -> MedicationsStore.alreadyTakenRow(row, replacedTake)
            else -> MedicationsStore.reopenedRow(row, now = HLClock.now())
        }
    }
}

private fun MedicationsStore.showRestored(shown: (MedicationIntake) -> MedicationIntake) {
    val rows = todayIntakes.map(shown)
    if (rows == todayIntakes) return
    // An answer read before does not know it.
    bumpMutationGeneration()
    todayIntakes = rows
    onIntakesDidChange?.invoke()
}

// omitted: waitingTake: `shown` says what the person sees, see `MedicationsRepository.updateIntake`
