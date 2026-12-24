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
import dev.healthlog.android.designsystem.HLCard
import dev.healthlog.android.designsystem.HLControlWord
import dev.healthlog.android.designsystem.HLLayout
import dev.healthlog.android.designsystem.HLPage
import dev.healthlog.android.designsystem.HLSettingsToggleRow
import dev.healthlog.android.designsystem.HLSheetScaffold
import dev.healthlog.android.designsystem.HLSpace
import dev.healthlog.android.designsystem.HLText
import dev.healthlog.android.designsystem.HLTextRole
import dev.healthlog.android.designsystem.LocalDismiss
import dev.healthlog.android.designsystem.Text
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.models.AccountDeletionCopy
import dev.healthlog.android.models.AccountDeletionPolicy
import dev.healthlog.android.models.AccountDeletionWire
import dev.healthlog.android.models.DataWipeReceipt
import dev.healthlog.android.stores.AppContainer
import dev.healthlog.android.stores.accountDeletionPolicy
import dev.healthlog.android.stores.wipeLocalDataAfterServerReset
import dev.healthlog.android.util.HLError
import dev.healthlog.android.util.Task
import dev.healthlog.android.util.absoluteString
import dev.healthlog.android.util.appendingPathComponent
import dev.healthlog.android.util.localized
import kotlinx.coroutines.CancellationException

object ResetDataScreen {
    const val consentToggleIdentifier = "resetData.consentToggle"
    const val continueButtonIdentifier = "resetData.continueButton"
    const val confirmFieldIdentifier = "resetData.confirmField"
    const val resetButtonIdentifier = "resetData.resetButton"
    const val doneButtonIdentifier = "resetData.doneButton"
    const val stepUpOpenButtonIdentifier = "resetData.stepUpOpenButton"

    /** The copy the server keeps for the way back could not be written: it deleted nothing, and says so. */
    fun resetErrorText(error: HLError): String =
        if (error is HLError.Server && error.status == 503 && error.code == AccountDeletionWire.copyFailedCode) localized("resetData.error.copyFailed") else error.localizedDescription
}

/** Deletes everything recorded; the account and its sign-in stay. In the frame of its sheet. */
@Composable
fun ResetDataScreen(container: AppContainer) {
    val openURL = LocalUriHandler.current
    val state = remember { DeletionSteps() }
    var policy by remember { mutableStateOf(AccountDeletionPolicy.initial(container.defaults)) }
    var receipt by remember { mutableStateOf<DataWipeReceipt?>(null) }
    LaunchedEffect(Unit) { policy = container.authStore.accountDeletionPolicy() }

    HLSheetScaffold(localizedString("resetData.navTitle"), isBusy = state.isWorking) {
        val dismiss = LocalDismiss.current
        HLPage {
            val webURL = state.stepUpWebURL
            val done = receipt
            when {
                done != null -> HLCard(localizedString("resetData.success.title")) {
                    Column(verticalArrangement = Arrangement.spacedBy(HLLayout.cardGap)) {
                        Text(AccountDeletionCopy.wipeSuccessMessage(done), HLTextRole.factLabel)
                        HLButton(HLControlWord.done.text, Modifier.testTag(ResetDataScreen.doneButtonIdentifier), variant = HLButton.Variant.primary, action = dismiss)
                    }
                }
                webURL != null -> StepUpInBrowserCard(
                    localizedString("resetData.stepUp.title"), localizedString("resetData.stepUp.body"), localizedString("resetData.stepUp.openButton"),
                    ResetDataScreen.stepUpOpenButtonIdentifier,
                ) { openURL.openUri(webURL) }
                state.step == DeletionSteps.Step.explain -> ExplainStep(state, policy)
                else -> state.TypeConfirmStep(
                    localizedString("resetData.confirmAction"), ResetDataScreen.confirmFieldIdentifier, ResetDataScreen.resetButtonIdentifier,
                ) { performReset(container, state) { receipt = it } }
            }
            state.error?.takeIf { done == null && webURL == null }?.let { DeletionError(localizedString("resetData.failed %@", it)) }
        }
    }
}

@Composable
private fun ExplainStep(state: DeletionSteps, policy: AccountDeletionPolicy) = Column(verticalArrangement = Arrangement.spacedBy(HLLayout.cardGap)) {
    Text(localizedString(if (policy.isImmediate) "resetData.explain.intro" else "resetData.grace.intro"), font = Font.hlBody, foregroundStyle = HLText.primary)
    Column(verticalArrangement = Arrangement.spacedBy(HLSpace.sm)) {
        Bullet(localizedString("resetData.explain.bullet.health"))
        Bullet(localizedString("resetData.explain.bullet.tokens"))
        Bullet(AccountDeletionCopy.resetFinalLine(policy))
    }
    Text(localizedString("resetData.explain.keepsAccount"), HLTextRole.factLabel)
    HLSettingsToggleRow(
        localizedString(if (policy.isImmediate) "resetData.explain.consent" else "resetData.grace.consent"), null,
        state.consentChecked, { state.consentChecked = it }, accessibilityID = ResetDataScreen.consentToggleIdentifier,
    )
    HLButton(
        localizedString("Continue"), Modifier.testTag(ResetDataScreen.continueButtonIdentifier), systemImage = "chevron.right",
        variant = HLButton.Variant.destructive, enabled = state.consentChecked,
    ) { state.step = DeletionSteps.Step.typeConfirm }
}

private fun performReset(container: AppContainer, state: DeletionSteps, succeeded: (DataWipeReceipt) -> Unit) {
    if (state.isWorking) return
    state.isWorking = true
    state.error = null
    Task {
        try {
            val receipt = container.accountDataResetRepo.resetAllData()
            container.wipeLocalDataAfterServerReset()
            succeeded(receipt)
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (error: HLError) {
            if (error.isMfaStepUpRequired) {
                state.stepUpWebURL = container.environment.baseURL?.appendingPathComponent("/settings/data")?.absoluteString
            } else {
                state.error = ResetDataScreen.resetErrorText(error)
            }
        } catch (_: Exception) {
            state.error = localized("Unknown error")
        } finally {
            state.isWorking = false
        }
    }
}

// inlined: successCard, bullet, typeConfirmStep, stepUpCard, errorBanner, requiredConfirmation: above and DeletionSteps.kt
// inlined: HLButtonPair, HLFormErrorText, delete, t_type_to_confirm_a6f8, back: DeletionSteps.kt
// omitted: tint: HLToggleStyle, the style of every switch, sets its green nearer to the switch than the row sets its red, so the switch of iOS turns green as well
