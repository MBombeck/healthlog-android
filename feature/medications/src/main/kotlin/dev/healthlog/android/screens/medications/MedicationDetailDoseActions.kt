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
import dev.healthlog.android.repositories.MedicationSnooze
import dev.healthlog.android.stores.MedicationsStore
import dev.healthlog.android.stores.derivedTodayIntakes
import dev.healthlog.android.stores.doseStateAsOfLabel
import dev.healthlog.android.stores.isDoseStateUnconfirmed
import dev.healthlog.android.stores.isSynthesizedPlaceholder
import dev.healthlog.android.stores.markIntakeQuick
import dev.healthlog.android.stores.markIntakeQuickUndoable
import dev.healthlog.android.util.HLClock
import dev.healthlog.android.util.Task
import dev.healthlog.android.util.UserDefaults
import dev.healthlog.android.widgetshared.MedicationDoseTone
import dev.healthlog.android.widgetshared.MedicationDoseWords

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
) {
    if (!MedicationDetailDoseActions.offersActions(medication)) return
    var takePulse by remember { mutableIntStateOf(0) }
    var isWorking by remember { mutableStateOf(false) }
    val haptics = LocalHapticFeedback.current
    OnChange(takePulse) { _, _ -> haptics.performHapticFeedback(HapticFeedbackType.Confirm) }

    val now = HLClock.now()
    val today = store.derivedTodayIntakes
    val rows = MedicationDetailDoseActions.todayDoses(medication.id, today)
    val dose = MedicationDetailDoseActions.currentOpenDose(medication.id, today, complianceDisplay, now)
    // Not confirmed yet: the times alone, and the buttons rest.
    val unconfirmed = store.isDoseStateUnconfirmed
    // No answer came: how old the state is, instead of due or overdue.
    val asOf = store.doseStateAsOfLabel

    fun run(dose: MedicationIntake, status: IntakeStatus) {
        if (isWorking) return
        isWorking = true
        onTap()
        Task {
            if (status == IntakeStatus.snoozed) store.markIntakeQuick(dose.id, IntakeStatus.snoozed) else store.markIntakeQuickUndoable(dose.id, status)
            isWorking = false
        }
    }

    HLCard(localizedString("med.detail.today.title"), Modifier.testTag("MedicationDetail.today")) {
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(HLSpace.md)) {
            if (rows.isNotEmpty()) HLFactGroup { for (row in rows) key(row.id) { DoseRow(row, unconfirmed, asOf) } }
            if (dose != null) {
                val look = MedicationDetailDoseActions.look(dose, now)
                val note = if (unconfirmed || asOf != null) null else MedicationDetailDoseActions.note(dose, look, now)
                if (note != null) Text(note, HLTextRole.note)
                Disabled(isWorking || unconfirmed) {
                    HLTileActions(
                        listOf(
                            HLTileActionItem(localizedString("med.dose.action.take"), "checkmark", "MedicationDetail.dose.take") {
                                takePulse += 1
                                run(dose, IntakeStatus.taken)
                            },
                            HLTileActionItem(localizedString("med.dose.action.skip"), "forward.end", "MedicationDetail.dose.skip") {
                                run(dose, IntakeStatus.skipped)
                            },
                        ),
                        subject = null,
                        Modifier.alpha(if (unconfirmed) 0.5f else 1f),
                    )
                    if (MedicationDetailDoseActions.canSnooze(dose)) {
                        HLLinkButton(MedicationDoseWords.snooze(MedicationSnooze.minutes), Modifier.testTag("MedicationDetail.dose.snooze")) {
                            run(dose, IntakeStatus.snoozed)
                        }
                    }
                }
            } else if (!unconfirmed) {
                MedicationDetailDoseActions.restingSentence(rows, now)?.let {
                    Text(it, HLTextRole.note, Modifier.testTag("MedicationDetail.today.sentence"))
                }
            }
        }
    }
}

@Composable
private fun DoseRow(dose: MedicationIntake, unconfirmed: Boolean, asOf: String?) {
    val look = MedicationDetailDoseActions.look(dose, HLClock.now())
    val aged = asOf.takeIf { look.phase.isOpen }
    HLFactRow(
        HLTimeFormat.time(MedicationDetailDoseActions.slot(dose), UserDefaults.standard),
        if (unconfirmed) "" else aged ?: MedicationDetailDoseActions.stateText(dose, look),
        Modifier.testTag("MedicationDetail.dose.state"),
        valueTint = if (aged != null) HLText.secondary else MedicationDetailDoseActions.color(look.tone),
    )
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
