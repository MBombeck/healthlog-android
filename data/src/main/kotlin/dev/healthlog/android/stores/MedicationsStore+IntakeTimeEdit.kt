package dev.healthlog.android.stores

import dev.healthlog.android.models.IntakeStatus
import dev.healthlog.android.models.MedicationIntake
import dev.healthlog.android.repositories.MedicationsRepository
import dev.healthlog.android.repositories.SeenIntake
import dev.healthlog.android.stores.MedicationsStore.WriteOutcome
import dev.healthlog.android.util.HLClock
import dev.healthlog.android.util.addingTimeInterval
import java.time.Instant

/** Seconds a time may lie ahead: two clocks never agree. */
val MedicationsStore.Companion.takenAtFutureSkew: Double
    get() = 5.0 * 60

/** Corrects the time and nothing else. */
suspend fun MedicationsStore.editIntakeTakenAt(
    medicationId: String,
    eventId: String,
    takenAt: Instant,
    shown: SeenIntake,
    now: Instant = HLClock.now(),
): WriteOutcome {
    if (takenAt > now.addingTimeInterval(MedicationsStore.takenAtFutureSkew) ||
        takenAt < now.addingTimeInterval(-MedicationsStore.takenAtMaxAge)
    ) {
        val err = takenAtOutOfRange()
        error = err
        return WriteOutcome.Failed(err)
    }
    return updateIntake(
        medicationId, eventId, MedicationsRepository.IntakePatch(takenAt = MedicationsRepository.PatchField.Value(takenAt)), shown,
    )
}

/** Shows what the patch says. Answers the row as it was, or null when there was nothing to show. */
internal fun MedicationsStore.optimisticallyApply(patch: MedicationsRepository.IntakePatch, toIntake: String): MedicationIntake? {
    val original = todayIntakes.firstOrNull { it.id == toIntake } ?: return null
    val patched = MedicationsStore.locallyPatched(original, with = patch) ?: return null
    bumpMutationGeneration()
    todayIntakes = todayIntakes.map { if (it.id == toIntake) patched else it }
    onIntakesDidChange?.invoke()
    return original
}

internal fun MedicationsStore.restoreIntakeSnapshot(original: MedicationIntake?) {
    if (original == null || todayIntakes.none { it.id == original.id }) return
    todayIntakes = todayIntakes.map { if (it.id == original.id) original else it }
    onIntakesDidChange?.invoke()
}

/** Null when the patch says nothing a row shows. */
internal fun MedicationsStore.Companion.locallyPatched(
    original: MedicationIntake,
    with: MedicationsRepository.IntakePatch,
): MedicationIntake? {
    if (with.takenAt is MedicationsRepository.PatchField.Absent && with.skipped == null) return null
    val takenAt = when (val field = with.takenAt) {
        is MedicationsRepository.PatchField.Absent -> original.takenAt
        is MedicationsRepository.PatchField.Null -> null
        is MedicationsRepository.PatchField.Value -> field.value
    }
    val skipped = with.skipped ?: (original.status == IntakeStatus.skipped)
    return MedicationIntake(
        id = original.id,
        medicationId = original.medicationId,
        scheduledAt = original.scheduledAt,
        takenAt = if (skipped) null else takenAt,
        status = when {
            skipped -> IntakeStatus.skipped
            takenAt != null -> IntakeStatus.taken
            else -> IntakeStatus.pending
        },
        snoozedUntil = original.snoozedUntil,
    )
}

// omitted: med_intake_taken_at_out_of_range: in MedicationsStore+IntakeMutations, for both ways to change a time
