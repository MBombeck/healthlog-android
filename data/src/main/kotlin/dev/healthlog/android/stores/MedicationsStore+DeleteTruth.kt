package dev.healthlog.android.stores

import dev.healthlog.android.models.IntakeStatus
import dev.healthlog.android.models.MedicationIntake
import dev.healthlog.android.services.AuthenticatedSessionLease
import dev.healthlog.android.services.MedicationReminderCompletion
import dev.healthlog.android.stores.MedicationsStore.IntakeTakenBack
import dev.healthlog.android.stores.MedicationsStore.WriteOutcome
import dev.healthlog.android.util.timeIntervalSince
import dev.healthlog.android.widgetshared.ResolvedReminderPlan
import java.time.Instant
import kotlin.math.abs

/** Where the dose of a row belongs. */
internal val MedicationIntake.slot: Instant
    get() = doseState?.slotInstant ?: scheduledAt

/** The slot the caller named, else the one of the row that holds the dose. */
internal fun MedicationsStore.Companion.slot(of: IntakeTakenBack, `in`: List<MedicationIntake>): Instant? =
    of.slotAt ?: `in`.firstOrNull { it.medicationId == of.medicationId && (it.id == of.eventId || it.id == of.optimisticRowId) }?.slot

/** The rows that go with the dose. */
internal fun MedicationsStore.Companion.rowsSettled(by: IntakeTakenBack, slotAt: Instant?, `in`: List<MedicationIntake>): Set<String> {
    val gone = rowsSettledByDeletedIntake(by.eventId, by.medicationId, slotAt, `in`)
    val optimistic = by.optimisticRowId
    return if (optimistic != null && `in`.any { it.id == optimistic }) gone + optimistic else gone
}

/** A mark on the row of the server was undone. When the dose is open again it is taken back like any other; the row stays. */
internal suspend fun MedicationsStore.finishReopenedRow(
    snapshot: MedicationIntake,
    outcome: WriteOutcome,
    writeKey: String?,
    sessionLease: AuthenticatedSessionLease,
) {
    if (!outcome.didLand || snapshot.status == IntakeStatus.taken || snapshot.status == IntakeStatus.skipped) return
    val takenBack = IntakeTakenBack(medicationId = snapshot.medicationId, slotAt = snapshot.slot, writeKey = writeKey)
    finishIntakeTakenBack(takenBack, landed = outcome == WriteOutcome.Success, sessionLease = sessionLease)
}

/** Whatever this device noted for the slot goes, or it would resolve the dose again. */
internal fun MedicationsStore.forgetTake(takenBack: IntakeTakenBack, slotAt: Instant?) {
    forgetOwnWrite(takenBack.writeKey)
    if (slotAt == null) return
    noteReopenedSlot(takenBack.medicationId, slotAt)
    resolvedDoseLedger.forgetSlot(medicationId = takenBack.medicationId, slotAt = slotAt)
    reopenDayBefore(takenBack.medicationId, slotAt)
    onDoseTakenBack?.invoke(MedicationReminderCompletion.ResolvedSlot(takenBack.medicationId, slotAt))
}
// inlined: beyondToday: LocalReminderFeed holds the doses of other days, `takeBack`

/** The row itself, and the one this device showed for the same dose. */
internal fun MedicationsStore.Companion.rowsSettledByDeletedIntake(
    eventId: String?,
    medicationId: String,
    slotAt: Instant?,
    `in`: List<MedicationIntake>,
): Set<String> = `in`.filter { row ->
    (eventId != null && row.id == eventId) ||
        (
            slotAt != null && row.medicationId == medicationId && row.isSynthesizedPlaceholder &&
                (row.status == IntakeStatus.taken || row.status == IntakeStatus.skipped) &&
                abs(row.slot.timeIntervalSince(slotAt)) <= ResolvedReminderPlan.driftTolerance
            )
}.map { it.id }.toSet()
