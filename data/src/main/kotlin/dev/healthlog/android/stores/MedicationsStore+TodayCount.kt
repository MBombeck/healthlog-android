package dev.healthlog.android.stores

import dev.healthlog.android.models.ComplianceSnapshot
import dev.healthlog.android.models.IntakeStatus
import dev.healthlog.android.models.Medication
import dev.healthlog.android.models.MedicationIntake
import dev.healthlog.android.models.excludingUntrackedMedications

data class MedicationTodayCount(
    val scheduled: Int,
    val taken: Int,
    /** Neither taken nor skipped. */
    val open: Int,
    val openMedicationIds: Set<String>,
) {
    val snapshot: ComplianceSnapshot
        get() = ComplianceSnapshot(scheduledToday = scheduled, takenToday = taken)

    companion object {
        fun from(intakes: List<MedicationIntake>, medications: List<Medication>): MedicationTodayCount {
            val rows = MedicationIntake.excludingUntrackedMedications(intakes, medications)
            val open = rows.filter { it.status != IntakeStatus.taken && it.status != IntakeStatus.skipped }
            return MedicationTodayCount(
                scheduled = rows.size,
                taken = rows.count { it.status == IntakeStatus.taken },
                open = open.size,
                openMedicationIds = open.map { it.medicationId }.toSet(),
            )
        }
    }
}

sealed interface MedicationTodayState {
    /** Nothing loaded: the server's own figures stand. */
    data object Unknown : MedicationTodayState
    data class Unconfirmed(val scheduled: Int) : MedicationTodayState
    data class Confirmed(val count: MedicationTodayCount) : MedicationTodayState
}

val MedicationsStore.todayState: MedicationTodayState
    get() {
        val rows = derivedTodayIntakes
        if (!hasLoadedMedications && rows.isEmpty()) return MedicationTodayState.Unknown
        val count = MedicationTodayCount.from(rows, medications)
        return when {
            isDoseStateUnconfirmed -> MedicationTodayState.Unconfirmed(count.scheduled)
            doseConfirmation.asOf == null -> MedicationTodayState.Unknown
            else -> MedicationTodayState.Confirmed(count)
        }
    }

// omitted: MedicationDigestFilter: the hints of the home page, with its package
// omitted: visible, isMedicationFact, isDoseHint, factValue: members of MedicationDigestFilter
