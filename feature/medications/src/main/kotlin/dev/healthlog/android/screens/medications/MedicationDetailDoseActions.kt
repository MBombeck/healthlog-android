package dev.healthlog.android.screens.medications

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import dev.healthlog.android.designsystem.Disabled
import dev.healthlog.android.designsystem.HLCard
import dev.healthlog.android.designsystem.HLColor
import dev.healthlog.android.designsystem.HLFactGroup
import dev.healthlog.android.designsystem.HLFactRow
import dev.healthlog.android.designsystem.HLLinkButton
import dev.healthlog.android.designsystem.HLSpace
import dev.healthlog.android.designsystem.HLText
import dev.healthlog.android.designsystem.HLTextRole
import dev.healthlog.android.designsystem.HLTileActionItem
import dev.healthlog.android.designsystem.HLTileActions
import dev.healthlog.android.designsystem.HLTimeFormat
import dev.healthlog.android.designsystem.OnChange
import dev.healthlog.android.designsystem.Text
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.models.ComplianceDisplay
import dev.healthlog.android.models.IntakeStatus
import dev.healthlog.android.models.Medication
import dev.healthlog.android.models.MedicationIntake
import dev.healthlog.android.models.MedicationTapDose
import dev.healthlog.android.models.plannedDose
import dev.healthlog.android.models.slotAt
import dev.healthlog.android.repositories.MedicationSnooze
import dev.healthlog.android.stores.MedicationsStore
import dev.healthlog.android.stores.derivedTodayIntakes
import dev.healthlog.android.stores.doseStateAsOfLabel
import dev.healthlog.android.stores.isDoseStateUnconfirmed
import dev.healthlog.android.stores.isSynthesizedPlaceholder
import dev.healthlog.android.stores.markIntakeQuick
import dev.healthlog.android.stores.markIntakeQuickUndoable
import dev.healthlog.android.stores.openDosesOverMidnight
import dev.healthlog.android.stores.tapDose
import dev.healthlog.android.util.Calendar
import dev.healthlog.android.util.HLClock
import dev.healthlog.android.util.Task
import dev.healthlog.android.util.UserDefaults
import dev.healthlog.android.widgetshared.MedicationDoseTone
import dev.healthlog.android.widgetshared.MedicationDoseWords
import java.time.Instant
import java.time.ZoneId

/**
 * The Today card of the page: every dose of today with its state, then Taken
 * and Skipped for the one that waits, and "Remind me later" as the quiet third.
 * The ways through the store are those of the card in the list, so the undo and
 * the notice about a dose already taken come here as well.
 */
@Composable
fun MedicationDetailDoseActions(
    medication: Medication,
    store: MedicationsStore,
    /** Its `currentDose` names the dose the buttons act on. Null before it is read. */
    complianceDisplay: ComplianceDisplay? = null,
    /** The page takes away what the last tap was refused for. */
    onTap: () -> Unit = {},
    /** Only a dose hours ahead is open: the page opens the form. */
    onAsk: (status: IntakeStatus, slot: Instant) -> Unit = { _, _ -> },
) {
    if (!MedicationDetailDoseActions.offersActions(medication)) return
    var takePulse by remember { mutableIntStateOf(0) }
    var isWorking by remember { mutableStateOf(false) }
    val haptics = LocalHapticFeedback.current
    OnChange(takePulse) { _, _ -> haptics.performHapticFeedback(HapticFeedbackType.Confirm) }

    val now = HLClock.now()
    val zone = store.profileTimeZone
    val earlier = store.openDosesOverMidnight(now)
    val tap = store.tapDose(medication, now, earlier)
    // Last evening's dose stands here while it can be taken.
    val today = earlier + store.derivedTodayIntakes
    val rows = MedicationDetailDoseActions.todayDoses(medication.id, today)
    // The head of the page names it when it is the same for all.
    val varies = !medication.plannedDose(slot = null).isNamed
    val amounts = { row: MedicationIntake -> if (varies) medication.plannedDose(MedicationDetailDoseActions.slot(row), zone).text else null }
    val dose = MedicationDetailDoseActions.currentOpenDose(medication.id, today, complianceDisplay, now, tap)
    // Not confirmed yet: the times alone, and the buttons rest.
    val unconfirmed = store.isDoseStateUnconfirmed
    // No answer came: how old the state is, instead of due or overdue.
    val asOf = store.doseStateAsOfLabel

    fun run(dose: MedicationIntake, status: IntakeStatus) {
        if (isWorking) return
        if (tap is MedicationTapDose.Ask) return onAsk(status, tap.intake.slotAt)
        isWorking = true
        onTap()
        Task {
            if (status == IntakeStatus.snoozed) store.markIntakeQuick(dose.id, IntakeStatus.snoozed) else store.markIntakeQuickUndoable(dose.id, status)
            isWorking = false
        }
    }

    HLCard(localizedString("med.detail.today.title"), Modifier.testTag("MedicationDetail.today")) {
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(HLSpace.md)) {
            if (rows.isNotEmpty()) HLFactGroup { for (row in rows) key(row.id) { DoseRow(row, amounts(row), unconfirmed, asOf, zone) } }
            if ((dose == null || tap is MedicationTapDose.Ask) && !unconfirmed) {
                MedicationDetailDoseActions.restingSentence(rows, now)?.let {
                    Text(it, HLTextRole.note, Modifier.testTag("MedicationDetail.today.sentence"))
                }
            }
            if (dose != null) {
                val look = MedicationDetailDoseActions.look(dose, now)
                val note = if (unconfirmed || asOf != null) null else MedicationDetailDoseActions.note(dose, look, now, zone)
                // What the two buttons below are about. Those that open the form book no dose, so they name none.
                val named = if (tap is MedicationTapDose.Ask) null else MedicationTapDose.words(MedicationDetailDoseActions.slot(dose), now, zone)
                if (named != null) Text(named, HLTextRole.note, Modifier.testTag("MedicationDetail.dose.named"))
                if (note != null) Text(note, HLTextRole.note)
                Disabled(isWorking || unconfirmed) {
                    HLTileActions(
                        listOf(
                            HLTileActionItem(localizedString("med.dose.action.take"), "checkmark", "MedicationDetail.dose.take") {
                                if (tap !is MedicationTapDose.Ask) takePulse += 1
                                run(dose, IntakeStatus.taken)
                            },
                            HLTileActionItem(localizedString("med.dose.action.skip"), "forward.end", "MedicationDetail.dose.skip") {
                                run(dose, IntakeStatus.skipped)
                            },
                        ),
                        subject = named,
                        Modifier.alpha(if (unconfirmed) 0.5f else 1f),
                    )
                    // The form has no "Later", and a dose hours ahead needs none.
                    if (MedicationDetailDoseActions.canSnooze(dose) && tap !is MedicationTapDose.Ask) {
                        HLLinkButton(MedicationDoseWords.snooze(MedicationSnooze.minutes), Modifier.testTag("MedicationDetail.dose.snooze")) {
                            run(dose, IntakeStatus.snoozed)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun DoseRow(dose: MedicationIntake, amount: String?, unconfirmed: Boolean, asOf: String?, zone: ZoneId) {
    val look = MedicationDetailDoseActions.look(dose, HLClock.now())
    val aged = asOf.takeIf { look.phase.isOpen }
    HLFactRow(
        listOfNotNull(MedicationDetailDoseActions.slotLabel(dose, HLClock.now(), zone), amount).joinToString(", "),
        if (unconfirmed) "" else aged ?: MedicationDetailDoseActions.stateText(dose, look, zone),
        Modifier.testTag("MedicationDetail.dose.state"),
        valueTint = if (aged != null) HLText.secondary else MedicationDetailDoseActions.color(look.tone),
    )
}

/** The time of a dose, with the day for one of last evening. */
fun MedicationDetailDoseActions.slotLabel(dose: MedicationIntake, now: Instant, zone: ZoneId = HLClock.zone()): String {
    val slot = slot(dose)
    return if (Calendar(zone).isDate(slot, inSameDayAs = now)) HLTimeFormat.time(slot, UserDefaults.standard, zone) else MedicationCard.relativeDateTime(slot, now, zone)
}

/** Only a row of the server can hold a snooze. */
fun MedicationDetailDoseActions.canSnooze(dose: MedicationIntake): Boolean = !dose.isSynthesizedPlaceholder

fun MedicationDetailDoseActions.color(tone: MedicationDoseTone): Color = when (tone) {
    MedicationDoseTone.quiet, MedicationDoseTone.muted -> HLText.secondary
    MedicationDoseTone.due -> HLText.primary
    MedicationDoseTone.warning, MedicationDoseTone.late -> HLColor.statusWarn
    MedicationDoseTone.critical -> HLColor.statusBad
    MedicationDoseTone.success -> HLColor.statusOK
}
