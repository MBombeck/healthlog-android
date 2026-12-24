package dev.healthlog.android.screens.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import dev.healthlog.android.designsystem.Disabled
import dev.healthlog.android.designsystem.Font
import dev.healthlog.android.designsystem.HLAdaptiveSegmentedPicker
import dev.healthlog.android.designsystem.HLButton
import dev.healthlog.android.designsystem.HLDateFormat
import dev.healthlog.android.designsystem.HLIdentifierText
import dev.healthlog.android.designsystem.HLLayout
import dev.healthlog.android.designsystem.HLPage
import dev.healthlog.android.designsystem.HLRadius
import dev.healthlog.android.designsystem.HLRowTitle
import dev.healthlog.android.designsystem.HLSheetScaffold
import dev.healthlog.android.designsystem.HLSpace
import dev.healthlog.android.designsystem.HLTextField
import dev.healthlog.android.designsystem.HLTextRole
import dev.healthlog.android.designsystem.LocalDismiss
import dev.healthlog.android.designsystem.ProgressView
import dev.healthlog.android.designsystem.QRCodeImage
import dev.healthlog.android.designsystem.RoundedRectangle
import dev.healthlog.android.designsystem.ShareLink
import dev.healthlog.android.designsystem.Text
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.models.auth.MfaDisableRequestBody
import dev.healthlog.android.models.auth.MfaManagementOperation
import dev.healthlog.android.models.auth.MfaStatus
import dev.healthlog.android.models.auth.WebAuthnKeyName
import dev.healthlog.android.services.ConsumableElevation
import dev.healthlog.android.stores.AccountSecurityStore
import dev.healthlog.android.stores.AppContainer
import dev.healthlog.android.stores.offeredProofMethods
import dev.healthlog.android.util.Task
import dev.healthlog.android.util.iso8601WithFractional

/** The codes for the day the phone is gone. They are shown once. */
@Composable
fun RecoveryCodesView(codes: List<String>) = Column(verticalArrangement = Arrangement.spacedBy(HLSpace.md)) {
    val context = LocalContext.current
    HLRowTitle(localizedString("settings.security.twoFactor.recovery.saveTitle"))
    Text(localizedString("settings.security.twoFactor.recovery.saveBody"), HLTextRole.rowSubtitle)
    Column(
        Modifier.fillMaxWidth().clip(RoundedRectangle(HLRadius.sm)).background(HLTextField.plate).padding(HLSpace.md),
        Arrangement.spacedBy(HLSpace.xs),
    ) { for (code in codes) HLIdentifierText(code, style = Font.TextStyle.body, monospaced = true) }
    HLButton(localizedString("settings.security.twoFactor.recovery.share"), systemImage = "square.and.arrow.up", variant = HLButton.Variant.secondary) {
        ShareLink.text(context, codes.joinToString("\n"))
    }
}

private enum class TotpStep { verifySetup, scan, verifyConfirm, recovery }

/** Turns the authenticator on: prove, scan, enter the first code, prove again, keep the codes. */
@Composable
fun TotpEnableSheet(container: AppContainer) {
    val store = container.accountSecurityStore
    var step by remember { mutableStateOf(TotpStep.verifySetup) }
    var code by remember { mutableStateOf("") }
    var codes by remember { mutableStateOf(emptyList<String>()) }

    // A proof the server did not spend, because only the code was wrong.
    var heldElevation by remember { mutableStateOf<ConsumableElevation?>(null) }

    suspend fun confirm(with: ConsumableElevation) {
        store.confirmTotp(code = code, elevation = with)
        val revealed = store.consumeRevealedRecoveryCodes()
        if (revealed != null) {
            heldElevation = null
            codes = revealed
            step = TotpStep.recovery
            return
        }
        heldElevation = with.takeUnless { it.isSpent }
        step = TotpStep.scan
    }

    HLSheetScaffold(localizedString("settings.security.twoFactor.enable.sheetTitle")) {
        val dismiss = LocalDismiss.current
        HLPage {
            when (step) {
                TotpStep.verifySetup -> StepUpArmPicker(
                    container, requiresFresh = MfaManagementOperation.totpSetup.requiresFreshFactor(accountHasSecondFactor = store.hasSecondFactor), hasTotp = false,
                    proofMethods = store.offeredProofMethods,
                ) { elevation ->
                    store.beginTotpSetup(elevation)
                    if (store.pendingTotpSetup != null) step = TotpStep.scan
                }
                TotpStep.scan -> ScanStep(store, code, { code = it }) {
                    val held = heldElevation
                    if (held != null && !held.isSpent) Task { confirm(with = held) } else step = TotpStep.verifyConfirm
                }
                TotpStep.verifyConfirm -> StepUpArmPicker(container, MfaManagementOperation.totpConfirm, hasTotp = false) { confirm(with = it) }
                TotpStep.recovery -> Column(verticalArrangement = Arrangement.spacedBy(HLLayout.cardGap)) {
                    RecoveryCodesView(codes)
                    HLButton(localizedString("settings.security.twoFactor.done"), variant = HLButton.Variant.primary) {
                        store.clearPendingTotpSetup()
                        dismiss()
                    }
                }
            }
        }
    }
}

@Composable
private fun ScanStep(store: AccountSecurityStore, code: String, onChange: (String) -> Unit, proceed: () -> Unit) {
    val setup = store.pendingTotpSetup
    if (setup == null) {
        ProgressView()
        return
    }
    Column(verticalArrangement = Arrangement.spacedBy(HLSpace.md)) {
        HLRowTitle(localizedString("settings.security.twoFactor.enrol.scanTitle"))
        Box(Modifier.fillMaxWidth(), Alignment.Center) { QRCodeImage(setup.otpauthUri, side = 200.dp) }
        Text(localizedString("settings.security.twoFactor.enrol.manualLabel"), HLTextRole.rowSubtitle)
        HLIdentifierText(setup.totpSecret, style = Font.TextStyle.callout, monospaced = true)
        val codeLabel = localizedString("settings.security.twoFactor.enrol.codeLabel")
        Text(codeLabel, HLTextRole.rowSubtitle)
        PlateField(label = null, code, onChange, PlateKind.code, spoken = codeLabel)
        HLButton(localizedString("settings.security.twoFactor.enrol.continue"), variant = HLButton.Variant.primary, enabled = code.length >= 6, action = proceed)
        store.actionError?.let { RedLine(it) }
    }
}

/** Turns the authenticator off, with a code of it or one of the recovery codes, and a proof beside it. */
@Composable
fun DisableTotpSheet(container: AppContainer) {
    val store = container.accountSecurityStore
    var code by remember { mutableStateOf("") }
    var useRecovery by remember { mutableStateOf(false) }
    var heldElevation by remember { mutableStateOf<ConsumableElevation?>(null) }
    HLSheetScaffold(localizedString("settings.security.twoFactor.disable.sheetTitle")) {
        val dismiss = LocalDismiss.current

        suspend fun disable(with: ConsumableElevation) {
            store.disableTotp(code = code, method = if (useRecovery) MfaDisableRequestBody.Method.recovery else MfaDisableRequestBody.Method.totp, elevation = with)
            if (store.actionError == null) {
                dismiss()
                return
            }
            heldElevation = with.takeUnless { it.isSpent }
        }

        HLPage {
            Text(localizedString("settings.security.twoFactor.disable.body"), HLTextRole.factLabel)
            HLAdaptiveSegmentedPicker(
                localizedString("settings.security.twoFactor.disable.method"), listOf(false, true), useRecovery, { useRecovery = it },
                { recovery -> localizedString(if (recovery) "settings.security.twoFactor.disable.methodRecovery" else "settings.security.twoFactor.disable.methodTotp") },
            )
            PlateField(
                label = null, code,
                {
                    code = it
                    store.clearActionError()
                },
                if (useRecovery) PlateKind.plain else PlateKind.code,
                spoken = localizedString(if (useRecovery) "settings.security.twoFactor.disable.methodRecovery" else "settings.security.twoFactor.disable.methodTotp"),
            )
            val held = heldElevation
            if (held != null && !held.isSpent) {
                HLButton(localizedString("settings.security.twoFactor.stepUp.retryHeld"), variant = HLButton.Variant.primary, enabled = code.isNotEmpty()) {
                    Task { disable(with = held) }
                }
            } else {
                StepUpArmPicker(container, MfaManagementOperation.totpDisable, hasTotp = store.isTotpEnabled) { disable(with = it) }
            }
            store.actionError?.let { RedLine(it) }
        }
    }
}

/** New recovery codes. The old ones stop working in the same moment. */
@Composable
fun RegenerateRecoveryCodesSheet(container: AppContainer) {
    val store = container.accountSecurityStore
    var codes by remember { mutableStateOf(emptyList<String>()) }
    var done by remember { mutableStateOf(false) }
    HLSheetScaffold(localizedString("settings.security.twoFactor.recovery.sheetTitle")) {
        val dismiss = LocalDismiss.current
        HLPage {
            if (done) {
                RecoveryCodesView(codes)
                HLButton(localizedString("settings.security.twoFactor.done"), variant = HLButton.Variant.primary, action = dismiss)
            } else {
                Text(localizedString("settings.security.twoFactor.recovery.regenerateBody"), HLTextRole.factLabel)
                StepUpArmPicker(container, MfaManagementOperation.recoveryRegenerate, hasTotp = store.isTotpEnabled) { elevation ->
                    store.regenerateRecoveryCodes(elevation)
                    store.consumeRevealedRecoveryCodes()?.let {
                        codes = it
                        done = true
                    }
                }
                store.actionError?.let { RedLine(it) }
            }
        }
    }
}

@Composable
fun SecurityKeyRenameSheet(container: AppContainer, key: MfaStatus.SecurityKey) {
    val store = container.accountSecurityStore
    var name by remember { mutableStateOf(key.name) }
    HLSheetScaffold(localizedString("settings.security.twoFactor.securityKeys.rename")) {
        val dismiss = LocalDismiss.current
        HLPage {
            PlateField(label = null, name, { name = it }, PlateKind.plain, spoken = localizedString("settings.security.twoFactor.securityKeys.rename"))
            Disabled(!WebAuthnKeyName.isValid(name)) {
                StepUpArmPicker(container, MfaManagementOperation.securityKeyRename, hasTotp = store.isTotpEnabled) { elevation ->
                    store.renameSecurityKey(id = key.id, name = name, elevation = elevation)
                    if (store.actionError == null) dismiss()
                }
            }
            // iOS shows a refusal here only on the page below; a sheet that stays open says why.
            store.actionError?.let { RedLine(it) }
        }
    }
}

@Composable
fun DeleteSecurityKeySheet(container: AppContainer, key: MfaStatus.SecurityKey) {
    val store = container.accountSecurityStore
    HLSheetScaffold(localizedString("settings.security.twoFactor.securityKeys.remove")) {
        val dismiss = LocalDismiss.current
        HLPage {
            Text(localizedString("settings.security.twoFactor.securityKeys.removeBody %@", key.name), HLTextRole.factLabel)
            StepUpArmPicker(container, MfaManagementOperation.securityKeyRemove, hasTotp = store.isTotpEnabled) { elevation ->
                store.deleteSecurityKey(id = key.id, elevation = elevation)
                if (store.actionError == null) dismiss()
            }
            store.actionError?.let { RedLine(it) }
        }
    }
}

object SecurityKeyDateFormat {
    /** Null for nothing, and for anything that is no moment. */
    fun shortDate(raw: String?): String? = raw?.ifEmpty { null }?.let(::iso8601WithFractional)?.let { HLDateFormat.date(it) }
}

// inlined: HLButtonLabel, hlPressable, size 200: the share button above
// inlined: HLSpace.md 4 of 6, font hlBody 2 of 3: PlateField is the field for a code and for a name
// inlined: font hlCaption 1 of 4: RedLine says every refusal
