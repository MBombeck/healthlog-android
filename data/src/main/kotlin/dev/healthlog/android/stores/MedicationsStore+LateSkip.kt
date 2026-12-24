package dev.healthlog.android.stores

import dev.healthlog.android.models.IntakeStatus
import dev.healthlog.android.models.MedicationIntake
import dev.healthlog.android.repositories.MedicationAlreadyTaken
import dev.healthlog.android.widgetshared.MedicationTakenVia
import java.time.Instant

// A skip or "later" must not take back a dose that was taken since, whichever
// surface or device recorded it. The write itself is guarded in
// `MedicationsRepository+LateSkip.kt`; here is what the phone knows.

internal fun MedicationsStore.knownTake(of: MedicationIntake, isSkip: Boolean): MedicationAlreadyTaken? =
    knownTake(medicationId = of.medicationId, slotAt = of.slot, isSkip = isSkip)

/**
 * [isSkip]: a dose the server recorded by itself does not stand against a skip,
 * where the server refuses the skip of a real one by itself. Never for "later".
 */
private fun MedicationsStore.knownTake(medicationId: String, slotAt: Instant, isSkip: Boolean): MedicationAlreadyTaken? {
    fun givesWay(source: String?): Boolean = isSkip && bulkAnswersAlreadyTaken && MedicationTakenVia.of(wire = source) == MedicationTakenVia.auto
    val row = todayIntakes.firstOrNull {
        it.isDose(of = medicationId, at = slotAt) && it.status == IntakeStatus.taken && !givesWay(it.takenVia)
    }
    if (row != null) return MedicationAlreadyTaken(takenAt = row.takenAt, source = row.takenVia)
    val dose = resolvedDoseLedger.read().lastOrNull {
        it.wasTaken && it.isSameSlot(medicationId = medicationId, slotAt = slotAt) && !givesWay(it.source)
    } ?: return null
    return MedicationAlreadyTaken(takenAt = dose.takenAt, source = dose.source)
}

/** A skip or "later" on a row that is only behind the dose this phone knows of never goes out: the row shows the dose instead. */
internal fun MedicationsStore.refusedLateMark(original: MedicationIntake, status: IntakeStatus): MedicationAlreadyTaken? {
    val take = knownTake(of = original, isSkip = status == IntakeStatus.skipped) ?: return null
    error = take.notice
    settleRefusedMark(original.id, original, take)
    return take
}

// omitted: knowsTake, confirmsUntaken, slotReach, hasList: a tap on the wrist can be hours old; there is no watch here
// omitted: slotOfGuardedSkip, recordSkip: every skip goes out by its slot here, see `answer`
