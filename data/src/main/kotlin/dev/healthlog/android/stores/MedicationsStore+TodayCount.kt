package dev.healthlog.android.stores

import dev.healthlog.android.models.ComplianceSnapshot
import dev.healthlog.android.models.DailyDigest
import dev.healthlog.android.models.DailyPriorityItem
import dev.healthlog.android.models.IntakeStatus
import dev.healthlog.android.models.Medication
import dev.healthlog.android.models.MedicationIntake
import dev.healthlog.android.models.excludingUntrackedMedications
import dev.healthlog.android.util.localized

data class MedicationTodayCount(
    val scheduled: Int,
    val taken: Int,
    /** Neither taken nor skipped. */
    val open: Int,
    val openMedicationIds: Set<String>,
    /** With a dose of a day before that can still be taken. It is not one of today's, and it waits all the same. */
    val earlierMedicationIds: Set<String> = emptySet(),
) {
    val isAnythingOpen: Boolean get() = open > 0 || earlierMedicationIds.isNotEmpty()

    /** Whose dose waits, of today or of before. */
    val waitingMedicationIds: Set<String> get() = openMedicationIds + earlierMedicationIds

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
            else -> MedicationTodayState.Confirmed(count.copy(earlierMedicationIds = openDosesOverMidnight().map { it.medicationId }.toSet()))
        }
    }

/**
 * What the start page may say about doses. The digest is minutes old and can
 * still name a dose that is taken on this phone; today's confirmed rows decide.
 */
object MedicationDigestFilter {
    /** A hint that asks for a dose. */
    fun isDoseHint(item: DailyPriorityItem): Boolean = item.actions.any { it.intent == "dose.log" }

    /** The medication the hint means, from the `highlight` of its link. */
    fun medicationId(of: DailyPriorityItem): String? = of.actions.firstNotNullOfOrNull { action ->
        action.href?.substringAfter('?', "")?.substringBefore('#')?.split('&')
            ?.firstOrNull { it.startsWith("highlight=") }?.substringAfter('=')?.ifEmpty { null }
    }

    /** Unknown keeps the hint, unconfirmed drops it, and confirmed asks the rows, and what is open from before. */
    fun visible(items: List<DailyPriorityItem>, state: MedicationTodayState): List<DailyPriorityItem> = items.filter { item ->
        if (!isDoseHint(item)) return@filter true
        when (state) {
            MedicationTodayState.Unknown -> true
            is MedicationTodayState.Unconfirmed -> false
            is MedicationTodayState.Confirmed -> medicationId(of = item)?.let { it in state.count.waitingMedicationIds } ?: state.count.isAnythingOpen
        }
    }

    fun isMedicationFact(fact: DailyDigest.TodayFact): Boolean = fact.kind == "medication" || fact.kind == "medications" || fact.moduleKey == "medications"

    /** The value of the medication fact: the confirmed tally, before that only how many are planned. */
    fun factValue(server: String, state: MedicationTodayState): String = when (state) {
        MedicationTodayState.Unknown -> server
        is MedicationTodayState.Unconfirmed -> if (state.scheduled > 0) localized("dashboard.compliance.dosesToday %lld", state.scheduled) else server
        is MedicationTodayState.Confirmed ->
            if (state.count.scheduled > 0) localized("med.compliance.caption.taken", state.count.taken, state.count.scheduled) else server
    }
}
