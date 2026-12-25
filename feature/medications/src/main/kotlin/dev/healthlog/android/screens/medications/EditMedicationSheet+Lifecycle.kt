package dev.healthlog.android.screens.medications

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import dev.healthlog.android.designsystem.Disabled
import dev.healthlog.android.designsystem.Font
import dev.healthlog.android.designsystem.HLDateFormat
import dev.healthlog.android.designsystem.HLFormErrorText
import dev.healthlog.android.designsystem.HLRowTitle
import dev.healthlog.android.designsystem.HLSectionHeader
import dev.healthlog.android.designsystem.HLSettingsActionRow
import dev.healthlog.android.designsystem.HLText
import dev.healthlog.android.designsystem.HLTextRole
import dev.healthlog.android.designsystem.HlClosingAction
import dev.healthlog.android.designsystem.HlConfirmDestructive
import dev.healthlog.android.designsystem.LabeledContent
import dev.healthlog.android.designsystem.Section
import dev.healthlog.android.designsystem.Text
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.designsystem.relativeTime
import dev.healthlog.android.models.courseHasEnded
import dev.healthlog.android.models.titleKey
import dev.healthlog.android.stores.MedicationsStore
import dev.healthlog.android.util.Task

/**
 * Pause, resume, end and start inside the editor, by the same rule and with the
 * same words as the menu of the page. Each one closes the sheet once it went
 * through, so unsaved input asks first. With nothing to offer the section stays
 * away.
 */
@Composable
internal fun EditMedicationSheetState.lifecycleSection() {
    if (!showsLifecycleSection) return
    val actions = MedicationLifecycleAction.offered(medication)
    val pausedAt = medication.pausedAt
    Disabled(isProcessingLifecycle || isSaving) {
        Section(
            header = { HLSectionHeader(localizedString("med.lifecycle.section")) },
            // The one consequence the rows do not show: a pause does not count as missed.
            footer = if (MedicationLifecycleAction.pause in actions) ({ Text(localizedString("med.lifecycle.footer.active"), HLTextRole.note) }) else null,
        ) {
            if (!medication.active && !medication.courseHasEnded && pausedAt != null) {
                LabeledContent({ HLRowTitle(localizedString("med.lifecycle.paused.label")) }) {
                    Text(HLDateFormat.relativeTime(pausedAt), foregroundStyle = HLText.secondary)
                }
            }
            for (action in actions) {
                HLSettingsActionRow(
                    localizedString(action.titleKey), HLSettingsActionRow.Presents.confirm, Modifier.testTag("med.edit.lifecycle.${action.rawValue}"), icon = action.icon,
                ) {
                    if (action.asksFirst) showEndConfirm = true else closing.run(isDirty) { runLifecycle(action) }
                }
            }
            lifecycleError?.let { HLFormErrorText(it.userFacingDescription, font = Font.hlSubhead) }
        }
    }
    HlClosingAction(closing)
    val question = MedicationEndQuestion(medication)
    HlConfirmDestructive(
        question.title,
        isPresented = showEndConfirm,
        onDismiss = { showEndConfirm = false },
        confirm = question.confirm,
        message = question.message(discardingInput = isDirty),
        cancel = question.cancel,
        action = { runLifecycle(MedicationLifecycleAction.end) },
    )
}

/** An action, or the error of the last one. */
internal val EditMedicationSheetState.showsLifecycleSection: Boolean
    get() = MedicationLifecycleAction.offered(medication).isNotEmpty() || lifecycleError != null

/** Closes the sheet when it went through or waits; a refusal stands under the rows. */
internal fun EditMedicationSheetState.runLifecycle(action: MedicationLifecycleAction) {
    if (isProcessingLifecycle) return
    isProcessingLifecycle = true
    lifecycleError = null
    Task {
        try {
            when (val outcome = action.run(on = store, medicationID = medication.id)) {
                is MedicationsStore.WriteOutcome.Success, is MedicationsStore.WriteOutcome.Queued -> {
                    saveTick += 1
                    onSaved()
                }
                is MedicationsStore.WriteOutcome.Failed -> {
                    lifecycleError = outcome.error
                    saveErrorTick += 1
                }
            }
        } finally {
            isProcessingLifecycle = false
        }
    }
}
