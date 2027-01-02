package dev.healthlog.android.stores

import dev.healthlog.android.models.Medication
import dev.healthlog.android.models.MedicationDoseHistoryEnvelope
import dev.healthlog.android.models.MedicationDoseHistoryRow
import dev.healthlog.android.models.MedicationDoseHistoryStatus
import dev.healthlog.android.models.MedicationNextDose
import dev.healthlog.android.models.PaginatedIntakeEvent
import dev.healthlog.android.util.timeIntervalSince
import dev.healthlog.android.widgetshared.ResolvedDose
import dev.healthlog.android.widgetshared.ResolvedReminderPlan
import java.time.Instant
import kotlin.math.abs

// The history of a medication is the server's, read when its page opens. A dose
// that waits to be sent is not in it, so the page called the dose overdue and
// offered to mark it, under a card that had it as taken. Both kinds of the
// history are shown through here.

/** The history with the doses that wait to be sent in their places. One the server has as taken stays as it is. */
fun MedicationsStore.withWaitingDoses(history: MedicationDoseHistoryEnvelope, medication: Medication): MedicationDoseHistoryEnvelope {
    val waiting = waitingDoses(medication.id).filter { dose -> history.rows.none { it.intake?.takenAt != null && dose.isOn(medication.id, it.at) } }
    if (waiting.isEmpty()) return history
    fun isAnswered(slot: Instant) = waiting.any { it.isOn(medication.id, slot) } || isLeftBehind(slot, medication)
    val own = waiting.map { dose ->
        val row = history.rows.firstOrNull { dose.isOn(medication.id, it.at) }
        MedicationDoseHistoryRow(
            kind = "slot",
            at = row?.at ?: dose.slotAt,
            timeOfDay = row?.timeOfDay,
            statusRaw = (if (dose.wasTaken) MedicationDoseHistoryStatus.takenOnTime else MedicationDoseHistoryStatus.skipped).rawValue,
            stateRaw = if (dose.wasTaken) "taken" else "skipped",
            intake = MedicationDoseHistoryRow.Intake(
                id = row?.intake?.id ?: dose.writeKey, scheduledFor = dose.slotAt, takenAt = dose.takeTime, skipped = !dose.wasTaken,
            ),
            waits = true,
        )
    }
    return history.copy(
        rows = history.rows.filter { it.intake?.takenAt != null || !isAnswered(it.at) } + own,
        earlierSlots = history.earlierSlots.filterNot { isAnswered(it.at) },
        openDoses = history.openDoses?.filterNot { isAnswered(it.at) },
    )
}

/** The same for the intakes of a server without the other history. */
fun MedicationsStore.withWaitingDoses(intakes: List<PaginatedIntakeEvent>, medication: Medication): List<PaginatedIntakeEvent> {
    val marked = waitingDoses(medication.id)
    val waiting = marked.filter { dose -> intakes.none { it.takenAt != null && dose.isOn(medication.id, it.scheduledFor) } }
    if (marked.isEmpty()) return intakes
    val own = waiting.map { dose ->
        val row = intakes.firstOrNull { dose.isOn(medication.id, it.scheduledFor) }
        PaginatedIntakeEvent(
            id = row?.id ?: dose.writeKey.orEmpty(), takenAt = dose.takeTime, skipped = !dose.wasTaken,
            scheduledFor = row?.scheduledFor ?: dose.slotAt, waits = true,
        )
    }
    return intakes.filter { event ->
        event.takenAt != null || (waiting.none { it.isOn(medication.id, event.scheduledFor) } && !isLeftBehind(event.scheduledFor, medication))
    }.map { event -> if (marked.any { it.isOn(medication.id, event.scheduledFor) }) event.copy(waits = true) else event } + own
}

private val ResolvedDose.takeTime: Instant?
    get() = if (wasTaken) takenAt ?: recordedAt else null

/** One without a slot answers none; it stands beside them. */
private fun ResolvedDose.isOn(medicationId: String, slot: Instant): Boolean = !isExtra && isSameSlot(medicationId, slot)

/** Only what nothing on the server says yet. */
private fun MedicationsStore.waitingDoses(medicationId: String): List<ResolvedDose> =
    resolvedDoseLedger.notes().filter { it.medicationId == medicationId && it.isAwaitingUpload && it.writeKey !in contract.undoingWriteKeys }

/** The open dose of a plan that is counted from the last one, once a dose that waits has moved the plan on. */
private fun MedicationsStore.isLeftBehind(slot: Instant, medication: Medication): Boolean {
    val named = medication.nextDueAt ?: return false
    return abs(named.timeIntervalSince(slot)) <= ResolvedReminderPlan.driftTolerance &&
        MedicationNextDose.isLeftBehind(slot, settlingNextDose(listOf(medication)).single())
}
