package dev.healthlog.android.screens.medications

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import dev.healthlog.android.designsystem.Font
import dev.healthlog.android.designsystem.HLButton
import dev.healthlog.android.designsystem.HLButtonPair
import dev.healthlog.android.designsystem.HLCard
import dev.healthlog.android.designsystem.HLCardLayout
import dev.healthlog.android.designsystem.HLEmptyNote
import dev.healthlog.android.designsystem.HLEmptyNoteAlignment
import dev.healthlog.android.designsystem.HLFactGroup
import dev.healthlog.android.designsystem.HLFactRow
import dev.healthlog.android.designsystem.HLIconSize
import dev.healthlog.android.designsystem.HLInlineProgress
import dev.healthlog.android.designsystem.HLLayout
import dev.healthlog.android.designsystem.HLPage
import dev.healthlog.android.designsystem.HLRow
import dev.healthlog.android.designsystem.HLRowButton
import dev.healthlog.android.designsystem.HLRowDetail
import dev.healthlog.android.designsystem.HLRowLayout
import dev.healthlog.android.designsystem.HLSectionHeader
import dev.healthlog.android.designsystem.HLSettingsIconChip
import dev.healthlog.android.designsystem.HLSheetScaffold
import dev.healthlog.android.designsystem.HLSheetSize
import dev.healthlog.android.designsystem.HLSpace
import dev.healthlog.android.designsystem.HLText
import dev.healthlog.android.designsystem.HLTextRole
import dev.healthlog.android.designsystem.HlAcknowledgeAlert
import dev.healthlog.android.designsystem.HlErrorBannerOverlay
import dev.healthlog.android.designsystem.Image
import dev.healthlog.android.designsystem.LocalHlSheetStack
import dev.healthlog.android.designsystem.Text
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.models.InjectionSite
import dev.healthlog.android.models.IntakeStatus
import dev.healthlog.android.models.Medication
import dev.healthlog.android.models.countsAsActive
import dev.healthlog.android.models.plannedDose
import dev.healthlog.android.models.shownDose
import dev.healthlog.android.stores.BatchIntakeOutcome
import dev.healthlog.android.stores.InjectionSitePrefsStore
import dev.healthlog.android.stores.MedicationsStore
import dev.healthlog.android.stores.derivedTodayIntakes
import dev.healthlog.android.stores.openDosesOverMidnight
import dev.healthlog.android.stores.load
import dev.healthlog.android.stores.logIntakeFree
import dev.healthlog.android.stores.markAllDueQuick
import dev.healthlog.android.stores.markIntakeQuickUndoable
import dev.healthlog.android.stores.recentInjectionSites
import dev.healthlog.android.util.HLClock
import dev.healthlog.android.util.HLError
import dev.healthlog.android.util.Task

object MedicationQuickIntakeSheet {
    fun emptyNoteKey(`for`: MedicationQuickIntakeOptions): String = if (`for`.later.isEmpty()) "meds.quick.empty.title" else "meds.quick.empty.notYet"
}

/**
 * "Medication" in the capture sheet: the doses that are due, then what is taken
 * as needed, what comes later today, and the form for everything else. A single
 * dose that is due opens at once.
 */
@Composable
fun MedicationQuickIntakeSheet(store: MedicationsStore, injectionPrefs: InjectionSitePrefsStore, onDismiss: () -> Unit, onQueued: () -> Unit = {}) {
    var batchResult: BatchIntakeOutcome? by remember { mutableStateOf(null) }
    val handleOutcome: (MedicationsStore.WriteOutcome) -> Unit = { outcome ->
        if (outcome is MedicationsStore.WriteOutcome.Queued) onQueued()
        if (outcome !is MedicationsStore.WriteOutcome.Failed) onDismiss()
    }
    HLSheetScaffold(localizedString("meds.quick.title"), size = HLSheetSize.Standard) {
        val stack = LocalHlSheetStack.current
        val confirmTitle = localizedString("meds.quick.confirm.title")
        val formTitle = localizedString("med.dose.form.title")
        val openOption: (IntakeOption) -> Unit = { option ->
            stack?.push(confirmTitle) { MedicationQuickIntakeConfirm(store, injectionPrefs, option, onCommitOutcome = handleOutcome, onCancel = onDismiss) }
        }
        val openForm = {
            stack?.push(formTitle) { MedicationIntakeForm(store, presentation = MedicationIntakeForm.Presentation.pushed, onDone = handleOutcome) }
            Unit
        }
        val options = MedicationQuickIntakeOptions.resolve(store.medications, store.openDosesOverMidnight() + store.derivedTodayIntakes, now = HLClock.now(), timeZone = store.profileTimeZone)
        LaunchedEffect(Unit) {
            if (!store.hasLoadedMedications) store.load()
            val due = MedicationQuickIntakeOptions.resolve(store.medications, store.openDosesOverMidnight() + store.derivedTodayIntakes, now = HLClock.now(), timeZone = store.profileTimeZone).due
            due.singleOrNull()?.let(openOption)
        }
        val empty = MedicationLoggingEmptyState.resolve(store.hasLoadedMedications, hasActiveMedications = store.medications.any { it.countsAsActive })
        if (options.isEmpty && empty != MedicationLoggingEmptyState.nothingDue) {
            MedicationLoggingEmptyStateView(empty, store, onLogManually = openForm)
        } else {
            Chooser(store, options, openOption, openForm, handleOutcome) {
                batchResult = it
                onQueued()
            }
        }
    }
    val result = batchResult
    HlAcknowledgeAlert(
        localizedString("meds.quick.takeall.result.title"), isPresented = result != null,
        onDismiss = {
            batchResult = null
            if (result?.allConfirmed == true) onDismiss()
        },
        message = result?.let { localizedString("meds.quick.takeall.result.message", it.confirmed, it.total) },
    )
}

@Composable
private fun Chooser(
    store: MedicationsStore,
    options: MedicationQuickIntakeOptions,
    onOpen: (IntakeOption) -> Unit,
    onOpenForm: () -> Unit,
    onOutcome: (MedicationsStore.WriteOutcome) -> Unit,
    onBatch: (BatchIntakeOutcome) -> Unit,
) {
    var isBatchConfirming by remember { mutableStateOf(false) }
    HLPage {
        if (options.isEmpty) {
            HLEmptyNote(localizedString(MedicationQuickIntakeSheet.emptyNoteKey(options)), Modifier.padding(vertical = HLSpace.sm), HLEmptyNoteAlignment.center)
        }
        val due = options.due
        if (due.size >= 2) {
            HLButton(
                localizedString("meds.quick.takeall.cta", due.size), Modifier.testTag("meds.quick.takeall"), "checkmark.circle.fill", HLButton.Variant.secondary,
                isLoading = isBatchConfirming,
            ) {
                if (!isBatchConfirming) {
                    isBatchConfirming = true
                    Task {
                        try {
                            onBatch(store.markAllDueQuick(intakeIds = due.map { it.intake.id }))
                        } finally {
                            isBatchConfirming = false
                        }
                    }
                }
            }
        }
        if (due.isNotEmpty()) {
            HLCard {
                Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(HLLayout.rowGap)) {
                    for (option in due) key(option.id) {
                        Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(HLSpace.xxs)) {
                            HLRowButton({ onOpen(option) }, Modifier.testTag("meds.quick.chooser.row.${option.medication.id}")) {
                                val doseText = option.intake.slotDose.or { option.medication.plannedDose(option.intake.scheduledAt, store.profileTimeZone) }.text
                                HLRowLayout(
                                    option.medication.name, subtitle = HLRowDetail.text(doseText, MedicationDetailDoseActions.slotLabel(option.intake, HLClock.now(), store.profileTimeZone)),
                                    leading = { HLSettingsIconChip("pills.fill", HLText.secondary) },
                                )
                            }
                            option.medication.note?.let { MedicationNoteLine(it) }
                        }
                    }
                }
            }
        }
        AsNeededSection(store, options.asNeeded, onOutcome)
        if (options.later.isNotEmpty()) {
            HLSectionHeader(localizedString("meds.quick.later.header"))
            HLCard(layout = HLCardLayout.rows) {
                for (option in options.later) key(option.id) {
                    val doseText = option.intake.slotDose.or { option.medication.plannedDose(option.intake.scheduledAt, store.profileTimeZone) }.text
                    HLRow(
                        option.medication.name, Modifier.testTag("meds.quick.later.row.${option.medication.id}"),
                        detail = HLRowDetail.text(doseText), value = option.scheduledTimeString,
                    )
                }
            }
        }
        HLButton(
            localizedString("med.dose.form.title"), Modifier.testTag("meds.quick.freelog"), "square.and.pencil", HLButton.Variant.secondary, action = onOpenForm,
        )
    }
}

/** One tap writes the dose for now. */
@Composable
private fun AsNeededSection(store: MedicationsStore, medications: List<Medication>, onOutcome: (MedicationsStore.WriteOutcome) -> Unit) {
    if (medications.isEmpty()) return
    var recordingID: String? by remember { mutableStateOf(null) }
    val hint = localizedString("meds.quick.asneeded.hint")
    HLSectionHeader(localizedString("meds.quick.asneeded.header"))
    HLCard {
        Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(HLLayout.rowGap)) {
            for (medication in medications) key(medication.id) {
                HLRowButton(
                    {
                        recordingID = medication.id
                        Task {
                            try {
                                onOutcome(store.logIntakeFree(medicationId = medication.id, takenAt = HLClock.now(), skipped = false))
                            } finally {
                                recordingID = null
                            }
                        }
                    },
                    Modifier.testTag("meds.quick.asneeded.row.${medication.id}").semantics { onClick(label = hint, action = null) },
                    enabled = recordingID == null,
                ) {
                    HLRowLayout(
                        medication.name, subtitle = HLRowDetail.text(medication.shownDose),
                        leading = { HLSettingsIconChip("hand.tap", HLText.secondary) },
                        trailing = {
                            if (recordingID == medication.id) {
                                HLInlineProgress()
                            } else {
                                Image("checkmark.circle", font = Font.hlIcon(HLIconSize.rowAction), foregroundStyle = HLText.secondary)
                            }
                        },
                    )
                }
            }
        }
    }
}

/** One dose: what it is, when it was due, where it goes in, and the button that writes it. */
@Composable
fun MedicationQuickIntakeConfirm(
    store: MedicationsStore,
    injectionPrefs: InjectionSitePrefsStore,
    option: IntakeOption,
    onCommitOutcome: (MedicationsStore.WriteOutcome) -> Unit,
    onCancel: () -> Unit,
) {
    val medication = option.medication
    val haptics = LocalHapticFeedback.current
    var isSaving by remember { mutableStateOf(false) }
    var failedError: HLError? by remember { mutableStateOf(null) }
    var selectedSite: InjectionSite? by remember { mutableStateOf(null) }
    var recentSites by remember { mutableStateOf(emptyList<InjectionSite>()) }
    LaunchedEffect(Unit) {
        if (!medication.injectionSiteCaptureEnabled) return@LaunchedEffect
        injectionPrefs.refresh()
        recentSites = store.recentInjectionSites(medicationID = medication.id)
    }
    val commit: suspend () -> Unit = {
        val outcome = store.markIntakeQuickUndoable(
            option.intake.id, IntakeStatus.taken, injectionSite = if (medication.injectionSiteCaptureEnabled) selectedSite else null,
        )
        if (outcome is MedicationsStore.WriteOutcome.Failed) {
            val error = outcome.error
            // The site was taken off the list elsewhere: the choice starts again with what is allowed now.
            if (error is HLError.Server && error.status == 422 && error.code == "medications.intake.injection_site.disallowed") {
                selectedSite = null
                injectionPrefs.refresh(force = true)
                recentSites = store.recentInjectionSites(medicationID = medication.id)
            }
            failedError = error
            haptics.performHapticFeedback(HapticFeedbackType.Reject)
        } else {
            if (outcome is MedicationsStore.WriteOutcome.Success) haptics.performHapticFeedback(HapticFeedbackType.Confirm)
            onCommitOutcome(outcome)
        }
    }
    HlErrorBannerOverlay(failedError) {
        HLPage {
            HLCard {
                Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(HLSpace.md)) {
                    Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(HLSpace.md), Alignment.CenterVertically) {
                        HLSettingsIconChip("pills.fill", HLText.secondary)
                        Column(Modifier.weight(1f), Arrangement.spacedBy(HLSpace.xxs)) {
                            Text(medication.name, HLTextRole.objectName)
                            val doseText = option.intake.slotDose.or { medication.plannedDose(option.intake.scheduledAt, store.profileTimeZone) }.text
                            if (doseText.isNotEmpty()) Text(doseText, HLTextRole.factLabel)
                        }
                    }
                    medication.note?.let { MedicationNoteLine(it) }
                    HLFactGroup { HLFactRow(localizedString("meds.quick.confirm.scheduled"), MedicationDetailDoseActions.slotLabel(option.intake, HLClock.now(), store.profileTimeZone)) }
                }
            }
            if (medication.injectionSiteCaptureEnabled) {
                IntakeSitePickerSection(injectionPrefs.offeredSites(medication), recentSites, selectedSite) { selectedSite = it }
            }
            HLButtonPair(
                primary = {
                    HLButton(localizedString("meds.quick.commit"), Modifier.testTag("meds.quick.commit"), "checkmark.circle.fill", isLoading = isSaving) {
                        if (!isSaving) {
                            isSaving = true
                            failedError = null
                            Task {
                                try {
                                    commit()
                                } finally {
                                    isSaving = false
                                }
                            }
                        }
                    }
                },
                secondary = {
                    HLButton(localizedString("meds.quick.cancel"), Modifier.testTag("meds.quick.confirm.cancel"), variant = HLButton.Variant.secondary, action = onCancel)
                },
            )
        }
    }
}

// omitted: size, sheetSize, formHeight, chooserHeight: the sheet keeps one height; a page pushed in it never makes it jump
// inlined: content, chooserList, chooserRow, laterSection, asNeededRow, recordAsNeeded, autoAdvanceIfSingle, confirmAll, handleOutcome, summaryCard, commit: in the composables
// inlined: haptic 2 of 3: a button of the design system answers the tap itself
// inlined: alert, meds_quick_takeall_result_ok: HlAcknowledgeAlert with its own OK
// omitted: hlSheetContentHeight: the sheet keeps one height, see size
