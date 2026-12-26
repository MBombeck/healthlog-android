package dev.healthlog.android.screens.medications

import dev.healthlog.android.models.InjectionSite
import dev.healthlog.android.models.Medication
import dev.healthlog.android.models.MedicationAutoMarkTakenFormValue
import dev.healthlog.android.models.MedicationUnitsPerDose
import dev.healthlog.android.models.TimeOfDay
import dev.healthlog.android.models.displaySchedule
import dev.healthlog.android.repositories.MedicationsRepository
import dev.healthlog.android.util.trimmingWhitespacesAndNewlines
import java.time.Instant

/**
 * What the medication editor sends, as a value. The sheet copies its state into
 * this draft and the draft builds the patch, so a test can open one on a served
 * medication, change one field and read the exact body.
 *
 * `schedules` and the course travel only when the plan was touched,
 * `unitsPerDose`, `category` and `treatmentClass` only when they changed: a
 * category this app has no row for is never written back as something else.
 */
data class MedicationEditDraft(
    val name: String,
    val dose: String,
    /** The note as edited, and as it opened. Sent only when changed. */
    val note: String,
    val noteBaseline: String,
    val times: List<TimeOfDay>,
    /** Null: the stored category is one this app has no row for. */
    val category: MedicationCategoryOption?,
    val categoryBaseline: MedicationCategoryOption?,
    /** The chosen value when it is none of the app's own list: one of the person's, or the stored one this app cannot name. */
    val unlistedCategory: String? = null,
    val treatmentClass: MedicationTreatmentClassOption,
    val treatmentClassBaseline: MedicationTreatmentClassOption,
    val dosesPerUnitText: String,
    /** The pack size as it opened; emptying a stored one clears it. */
    val dosesPerUnitTextBaseline: String,
    val unitsPerDose: MedicationUnitsPerDose,
    val unitsPerDoseBaseline: MedicationUnitsPerDose,
    val notificationsEnabled: Boolean,
    val deliveryForm: MedicationDeliveryFormOption,
    val trackInjectionSites: Boolean,
    val allowedInjectionSites: Set<InjectionSite>,
    val cadenceKind: CadenceKind,
    val cadenceSub: CadenceSubControls,
    val startsOn: Instant?,
    val endsOn: Instant?,
    /** Null when the grace switch is off. */
    val graceMinutes: Int?,
    /** The raw choices per slot, with the edits in them. */
    val slotUnitsPerDose: Map<String, Double>,
    val intake: MedicationTrackIntakeFormValue,
    val autoMarkTaken: MedicationAutoMarkTakenFormValue,
    val scheduleBaseline: MedicationCadenceLogic.ScheduleSnapshot?,
    /** Null leaves the server's value. */
    val liveActivityEnabled: Boolean? = null,
    val criticalAlarmEnabled: Boolean? = null,
    /** Stored time to current time, for times moved by the editor so label, dose, units and windows follow along. */
    val moves: Map<TimeOfDay, TimeOfDay> = emptyMap(),
) {
    /** `init(prefill:)`: a draft exactly as the editor opens, every baseline equal to its value. */
    constructor(prefill: EditMedicationFormState) : this(
        name = prefill.name,
        dose = prefill.dose,
        note = prefill.note,
        noteBaseline = prefill.note,
        times = prefill.editorTimes,
        category = prefill.category,
        categoryBaseline = prefill.category,
        treatmentClass = prefill.treatmentClass,
        treatmentClassBaseline = prefill.treatmentClass,
        dosesPerUnitText = prefill.dosesPerUnitText,
        dosesPerUnitTextBaseline = prefill.dosesPerUnitText,
        unitsPerDose = prefill.unitsPerDose,
        unitsPerDoseBaseline = prefill.unitsPerDose,
        notificationsEnabled = prefill.notificationsEnabled,
        deliveryForm = prefill.deliveryForm,
        trackInjectionSites = prefill.trackInjectionSites,
        allowedInjectionSites = prefill.allowedInjectionSites,
        cadenceKind = prefill.cadenceKind,
        cadenceSub = prefill.cadenceSub,
        startsOn = prefill.startsOn,
        endsOn = prefill.endsOn,
        graceMinutes = prefill.graceMinutes.takeIf { prefill.editorGraceEnabled },
        slotUnitsPerDose = prefill.slotUnitsPerDose,
        intake = MedicationTrackIntakeFormValue(tracked = prefill.trackIntake, server = prefill.serverTrackIntake),
        autoMarkTaken = prefill.autoMarkTaken,
        scheduleBaseline = snapshot(prefill),
    )

    /** Read from the rhythm, the one handle for "once". */
    val isOneShot: Boolean
        get() = cadenceKind == CadenceKind.oneShot

    private val scheduleTimes: List<TimeOfDay>
        get() = if (cadenceKind == CadenceKind.asNeeded) emptyList() else times

    /** Whether the person touched anything that shapes the plan. Without, the write omits `schedules` and the server keeps its rows untouched. */
    val scheduleDidChange: Boolean
        get() = MedicationCadenceLogic.scheduleDidChange(
            baseline = scheduleBaseline,
            current = MedicationCadenceLogic.ScheduleSnapshot(
                cadenceKind = cadenceKind,
                cadenceSub = cadenceSub,
                times = times,
                startsOn = startsOn,
                endsOn = endsOn,
                isOneShot = isOneShot,
                graceMinutes = graceMinutes,
                slotUnitsPerDose = slotUnitsPerDose,
            ),
        )

    /** The category the write names, null when the row was left alone. */
    private fun categoryWrite(stored: String?): String? =
        if (category != null) category.wireValue.takeIf { category != categoryBaseline } else unlistedCategory?.takeIf { it.isNotEmpty() && it != stored }

    /** The body of `PUT /api/medications/{id}`. */
    fun patch(`for`: Medication): MedicationsRepository.MedicationPatch {
        val value = MedicationCadenceLogic.encode(cadenceKind, cadenceSub)
        // Rows the editor cannot hold as one rhythm are never rebuilt; a change
        // of the course still travels. A PRN medication that stays PRN never
        // rebuilds its rows either (a stored PRN row with its own dose survives).
        val entries = `for`.displaySchedule.entries
        val courseChanged = scheduleDidChange
        val keepsAsNeeded = cadenceKind == CadenceKind.asNeeded && scheduleBaseline?.cadenceKind == CadenceKind.asNeeded
        val scheduleChanged = courseChanged && !keepsAsNeeded && MedicationScheduleRows.isEditableAsOne(entries)
        // A rebuild carries the windows, the raw doses and the words of every
        // time that is still there: a replace resets what it does not name.
        val movedEntries = if (moves.isEmpty()) entries else MedicationScheduleRows.moved(entries, moves)
        val write = if (scheduleChanged) {
            MedicationCadenceLogic.scheduleWrite(
                value = value,
                times = scheduleTimes,
                graceMinutes = graceMinutes,
                existingDoseWindows = movedEntries.flatMap { it.doseWindows.orEmpty() },
                slotUnitsPerDose = slotUnitsPerDose,
                slotEchoes = MedicationScheduleRows.slotEchoes(movedEntries),
            )
        } else {
            null
        }
        val isInjection = deliveryForm == MedicationDeliveryFormOption.injection
        return MedicationsRepository.MedicationPatch(
            name = name.trimmingWhitespacesAndNewlines(),
            dose = dose.trimmingWhitespacesAndNewlines(),
            treatmentClass = treatmentClass.wireValue.takeIf { treatmentClass != treatmentClassBaseline },
            dosesPerUnit = MedicationFormLogic.parseDosesPerUnit(dosesPerUnitText),
            unitsPerDose = unitsPerDose.decimalValue.takeIf { unitsPerDose != unitsPerDoseBaseline },
            category = categoryWrite(stored = `for`.category),
            active = `for`.active,
            notificationsEnabled = notificationsEnabled,
            schedules = write?.schedules,
            oneShot = if (scheduleChanged) value.oneShot else null,
            startsOn = if (courseChanged) startsOn?.let(MedicationCadenceLogic::courseDay) else null,
            endsOn = if (courseChanged && !value.oneShot) endsOn?.let(MedicationCadenceLogic::courseDay) else null,
            deliveryForm = deliveryForm.wireValue,
            liveActivityEnabled = liveActivityEnabled,
            criticalAlarmEnabled = criticalAlarmEnabled,
            // The places belong to an injection only.
            trackInjectionSites = if (isInjection) trackInjectionSites else null,
            allowedInjectionSites = if (isInjection && trackInjectionSites) allowedInjectionSites.mapNotNull { it.serverRawValue }.sorted() else null,
            // A real boolean whenever the plan was rebuilt: a missing key would leave a medication "as needed" forever.
            asNeeded = write?.asNeeded,
            trackIntake = MedicationTrackIntakeWrite.value(intake, scheduleChanged = scheduleChanged),
            autoMarkTaken = autoMarkTaken.write,
            note = MedicationNoteWrite.value(edited = note, baseline = noteBaseline),
            // "No end date" and an emptied pack size are a null, the server keeps what a write does not name.
            clearsEndsOn = scheduleChanged && !value.oneShot && endsOn == null && scheduleBaseline?.endsOn != null,
            clearsDosesPerUnit = MedicationFormLogic.isDosesPerUnitCleared(dosesPerUnitText, baseline = dosesPerUnitTextBaseline),
        )
    }

    companion object {
        fun snapshot(of: EditMedicationFormState) = MedicationCadenceLogic.ScheduleSnapshot(
            cadenceKind = of.cadenceKind,
            cadenceSub = of.cadenceSub,
            times = of.editorTimes,
            startsOn = of.startsOn,
            endsOn = of.endsOn,
            isOneShot = of.cadenceKind == CadenceKind.oneShot,
            graceMinutes = of.graceMinutes.takeIf { of.editorGraceEnabled },
            slotUnitsPerDose = of.slotUnitsPerDose,
        )
    }
}
