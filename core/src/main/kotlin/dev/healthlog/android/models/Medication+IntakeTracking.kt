package dev.healthlog.android.models

/** False only when the server said so: then nothing is due and nothing reminds. */
val Medication.tracksIntake: Boolean
    get() = trackIntake != false

/** The server's word on whether a dose can be taken today. An older server says nothing, which is yes. */
val Medication.isIntakeActionable: Boolean
    get() = intakeActionable != false

/** Whether the medication offers Taken and Skip today. A past dose can be logged regardless. */
val Medication.offersIntakeActions: Boolean
    get() = tracksIntake && isIntakeActionable

/** The plan to show, for a record the stored one. Never plan anything from it. */
val Medication.displaySchedule: MedicationSchedule
    get() = if (tracksIntake) schedule else recordedSchedule ?: schedule

fun Medication.carryingCategoryLabel(label: String?): Medication = copy(categoryLabel = label)

/** This medication on another plan, so the editor opens a record on its stored one. */
fun Medication.replacingSchedule(schedule: MedicationSchedule): Medication = copy(schedule = schedule)

/**
 * Leaves out the rows of a medication kept as a record, and the open rows of
 * one that cannot be taken today. A row without a known medication stays.
 */
fun MedicationIntake.Companion.excludingUntrackedMedications(
    intakes: List<MedicationIntake>,
    medications: List<Medication>,
): List<MedicationIntake> {
    val untracked = medications.filter { !it.tracksIntake }.map { it.id }.toSet()
    val notActionable = medications.filter { !it.isIntakeActionable }.map { it.id }.toSet()
    if (untracked.isEmpty() && notActionable.isEmpty()) return intakes
    return intakes.filter { intake ->
        if (intake.medicationId in untracked) return@filter false
        if (intake.medicationId !in notActionable) return@filter true
        intake.status == IntakeStatus.taken || intake.status == IntakeStatus.skipped
    }
}
/** Whether this server can keep a medication as a record only: it says so, or one of its answers carried the field. */
fun Medication.Companion.serverKnowsTrackIntake(
    medications: List<Medication>,
    features: ServerFeatures? = ServerFeatureMirror.shared.current,
): Boolean = features?.trackIntake == true || medications.any { it.trackIntake != null }
