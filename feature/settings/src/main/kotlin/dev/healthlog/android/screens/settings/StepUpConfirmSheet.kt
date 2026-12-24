package dev.healthlog.android.screens.settings

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import dev.healthlog.android.designsystem.HLColor
import dev.healthlog.android.designsystem.HLPage
import dev.healthlog.android.designsystem.HLSheetScaffold
import dev.healthlog.android.designsystem.HLText
import dev.healthlog.android.designsystem.HLTextRole
import dev.healthlog.android.designsystem.LocalDismiss
import dev.healthlog.android.designsystem.Sheet
import dev.healthlog.android.designsystem.Text
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.stores.AccountSecurityStore
import dev.healthlog.android.stores.AppContainer
import dev.healthlog.android.stores.StepUpRetry
import dev.healthlog.android.stores.offeredProofMethods
import dev.healthlog.android.util.Task

/** Asks who is holding the phone before something leaves the account or gets in. */
@Composable
fun StepUpConfirmSheet(
    container: AppContainer,
    onConfirmed: (String) -> Unit,
    waiveWhen: ((AccountSecurityStore.TwoFactorState) -> Boolean)? = null,
    onWaived: (() -> Unit)? = null,
) {
    val security = container.accountSecurityStore
    HLSheetScaffold(localizedString("settings.security.twoFactor.stepUp.prompt"), Modifier.testTag("stepUp.record.sheet")) {
        val dismiss = LocalDismiss.current
        LaunchedEffect(Unit) {
            if (security.twoFactor !is AccountSecurityStore.TwoFactorState.Loaded) security.loadTwoFactor()
            // The account turned out to need no proof.
            if (waiveWhen?.invoke(security.twoFactor) == true) {
                onWaived?.invoke()
                dismiss()
            }
        }
        HLPage {
            Text(localizedString("stepUp.record.body"), HLTextRole.factLabel)
            when (security.twoFactor) {
                is AccountSecurityStore.TwoFactorState.Idle, is AccountSecurityStore.TwoFactorState.Loading -> CenteredProgress()
                else -> StepUpArmPicker(
                    container, requiresFresh = security.hasSecondFactor, hasTotp = security.isTotpEnabled, proofMethods = security.offeredProofMethods,
                ) { elevation ->
                    elevation.consume()?.let { proof ->
                        onConfirmed(proof.token)
                        dismiss()
                    }
                }
            }
        }
    }
}

/** `.stepUpConfirmation(_:)`: the sheet for a [retry] that asked, and the second attempt behind it. Leaving the sheet gives the attempt up. */
@Composable
fun StepUpConfirmation(
    container: AppContainer,
    retry: StepUpRetry,
    waiveWhen: ((AccountSecurityStore.TwoFactorState) -> Boolean)? = null,
    onWaived: (() -> Unit)? = null,
    onConfirmed: suspend () -> Unit,
) = Sheet(retry.isRequested, { if (retry.isRequested) retry.cancel() }) {
    StepUpConfirmSheet(
        container,
        onConfirmed = { token ->
            retry.supply(token)
            Task { onConfirmed() }
        },
        waiveWhen = waiveWhen,
        onWaived = {
            onWaived?.invoke()
            Task { onConfirmed() }
        },
    )
}

/** Being asked for proof is no failure, so it is not red. */
fun StepUpRetry.Companion.messageTint(`for`: String): Color = if (`for` == requiredMessage) HLText.secondary else HLColor.statusBad

// inlined: sheetBinding: StepUpConfirmation
// inlined: ProgressView: CenteredProgress
