package dev.healthlog.android.screens.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.testTag
import dev.healthlog.android.designsystem.Font
import dev.healthlog.android.designsystem.HLButton
import dev.healthlog.android.designsystem.HLLayout
import dev.healthlog.android.designsystem.HLPage
import dev.healthlog.android.designsystem.HLSettingsToggleRow
import dev.healthlog.android.designsystem.HLSheetScaffold
import dev.healthlog.android.designsystem.HLSpace
import dev.healthlog.android.designsystem.HLText
import dev.healthlog.android.designsystem.Text
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.models.AccountDeletionCopy
import dev.healthlog.android.models.AccountDeletionPolicy
import dev.healthlog.android.stores.AppContainer
import dev.healthlog.android.stores.accountDeletionPolicy
import dev.healthlog.android.stores.markPendingWebDeletion
import dev.healthlog.android.util.Task
import dev.healthlog.android.util.absoluteString
import dev.healthlog.android.util.appendingPathComponent
import dev.healthlog.android.util.localized

object DeleteAccountScreen {
    const val consentToggleIdentifier = "deleteAccount.consentToggle"
    const val continueButtonIdentifier = "deleteAccount.continueButton"
    const val confirmFieldIdentifier = "deleteAccount.confirmField"
    const val deleteButtonIdentifier = "deleteAccount.deleteButton"
    const val stepUpOpenButtonIdentifier = "deleteAccount.stepUpOpenButton"
}

/** Deletes the account and all that belongs to it, after two steps that say what that means. In the frame of its sheet. */
@Composable
fun DeleteAccountScreen(container: AppContainer) {
    val authStore = container.authStore
    val openURL = LocalUriHandler.current
    val state = remember { DeletionSteps() }
    var policy by remember { mutableStateOf(AccountDeletionPolicy.initial(container.defaults)) }
    LaunchedEffect(Unit) { policy = authStore.accountDeletionPolicy() }

    HLSheetScaffold(localizedString(if (policy.isImmediate) "Delete account permanently" else "Delete account"), isBusy = state.isWorking) {
        HLPage {
            val webURL = state.stepUpWebURL
            when {
                webURL != null -> StepUpInBrowserCard(
                    localizedString("deleteAccount.stepUp.title"), localizedString("deleteAccount.stepUp.body"), localizedString("deleteAccount.stepUp.openButton"),
                    DeleteAccountScreen.stepUpOpenButtonIdentifier,
                ) {
                    authStore.markPendingWebDeletion()
                    openURL.openUri(webURL)
                }
                state.step == DeletionSteps.Step.explain -> ExplainStep(state, policy)
                else -> state.TypeConfirmStep(
                    localizedString("Delete account forever"), DeleteAccountScreen.confirmFieldIdentifier, DeleteAccountScreen.deleteButtonIdentifier,
                ) { performDeletion(container, state) }
            }
            state.error?.takeIf { webURL == null }?.let { DeletionError(localizedString("Deletion failed: %@", it)) }
        }
    }
}

@Composable
private fun ExplainStep(state: DeletionSteps, policy: AccountDeletionPolicy) = Column(verticalArrangement = Arrangement.spacedBy(HLLayout.cardGap)) {
    Text(
        localizedString(if (policy.isImmediate) "If you continue, all your data will be permanently removed from the server:" else "deleteAccount.grace.intro"),
        font = Font.hlBody, foregroundStyle = HLText.primary,
    )
    Column(verticalArrangement = Arrangement.spacedBy(HLSpace.sm)) {
        Bullet(localizedString("All your measurements, insights and medications."))
        Bullet(localizedString("Local caches, tokens and device identifiers will be wiped too."))
        Bullet(AccountDeletionCopy.deleteFinalLine(policy))
    }
    HLSettingsToggleRow(
        localizedString(if (policy.isImmediate) "I understand that all data will be permanently deleted." else "deleteAccount.grace.consent"), null,
        state.consentChecked, { state.consentChecked = it }, accessibilityID = DeleteAccountScreen.consentToggleIdentifier,
    )
    HLButton(
        localizedString("Continue"), Modifier.testTag(DeleteAccountScreen.continueButtonIdentifier), systemImage = "chevron.right",
        variant = HLButton.Variant.destructive, enabled = state.consentChecked,
    ) { state.step = DeletionSteps.Step.typeConfirm }
}

/** Runs on when the sheet goes: the account is deleted or it is not. */
private fun performDeletion(container: AppContainer, state: DeletionSteps) {
    if (state.isWorking) return
    state.isWorking = true
    state.error = null
    Task {
        try {
            if (container.authStore.deleteAccount()) return@Task
            val error = container.authStore.lastError
            if (error?.isMfaStepUpRequired == true) {
                state.stepUpWebURL = container.environment.baseURL?.appendingPathComponent("/settings/account")?.absoluteString
            } else {
                state.error = error?.localizedDescription ?: localized("Unknown error")
            }
        } finally {
            state.isWorking = false
        }
    }
}

// inlined: headerTitle, introText, consentText, bullet, typeConfirmStep, stepUpCard, errorBanner, requiredConfirmation: ExplainStep and DeletionSteps.kt
// inlined: HLCard, HLButtonPair, HLFormErrorText, delete, t_type_to_confirm_a6f8, back: DeletionSteps.kt
// omitted: tint: HLToggleStyle, the style of every switch, sets its green nearer to the switch than the row sets its red, so the switch of iOS turns green as well
