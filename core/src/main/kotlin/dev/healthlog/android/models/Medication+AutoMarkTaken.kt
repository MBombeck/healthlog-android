package dev.healthlog.android.models

/** Whether the editor offers "record doses automatically": the server knows it and there are doses to record. */
fun Medication.offersAutoMarkTakenSwitch(canManage: Boolean): Boolean =
    autoMarkTaken != null && canManage && !asNeeded && tracksIntake

/** Whether the page adds "no reminders": only where a medication would otherwise remind. */
val Medication.saysNoReminders: Boolean
    get() = remindersActive == false && active && tracksIntake && !asNeeded &&
        !hasEndedCourseNow && courseStatus != MedicationCourseStatus.ended

/** The switch as shown, and the server's own value; null there means it is neither shown nor sent. */
data class MedicationAutoMarkTakenFormValue(val isOn: Boolean = false, val server: Boolean? = null) {
    constructor(from: Medication) : this(isOn = from.autoMarkTaken == true, server = from.autoMarkTaken)

    /** What the write names: only a change. */
    val write: Boolean?
        get() = if (server == null || isOn == server) null else isOn
}
/** Whoever sees another person's record needs the right to write medications. */
val AccountAccess.canManageMedications: Boolean
    get() = active?.allows(AccountAccessSection.medications, write = true) ?: true
