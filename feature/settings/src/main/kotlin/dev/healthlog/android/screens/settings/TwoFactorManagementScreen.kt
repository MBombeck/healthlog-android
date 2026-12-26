package dev.healthlog.android.screens.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import dev.healthlog.android.designsystem.HLButton
import dev.healthlog.android.designsystem.HLCard
import dev.healthlog.android.designsystem.HLLayout
import dev.healthlog.android.designsystem.HLNavigationPage
import dev.healthlog.android.designsystem.HLPage
import dev.healthlog.android.designsystem.HLSettingsActionRow
import dev.healthlog.android.designsystem.HLSpace
import dev.healthlog.android.designsystem.HLTextRole
import dev.healthlog.android.designsystem.Sheet
import dev.healthlog.android.designsystem.Text
import dev.healthlog.android.designsystem.font
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.models.auth.MfaManagementOperation
import dev.healthlog.android.models.auth.MfaStatus
import dev.healthlog.android.services.ConsumableElevation
import dev.healthlog.android.stores.AccountSecurityStore
import dev.healthlog.android.stores.AppContainer
import dev.healthlog.android.stores.StepUpArms
import dev.healthlog.android.stores.offeredProofMethods
import dev.healthlog.android.util.HLError
import dev.healthlog.android.util.Task
import dev.healthlog.android.util.localized
import kotlinx.coroutines.CancellationException

/** The authenticator, its recovery codes, and the security keys. */
@Composable
fun TwoFactorManagementScreen(container: AppContainer, onBack: () -> Unit) {
    val store = container.accountSecurityStore
    var showEnable by remember { mutableStateOf(false) }
    var showDisable by remember { mutableStateOf(false) }
    var showRegenerate by remember { mutableStateOf(false) }
    var renameTarget by remember { mutableStateOf<MfaStatus.SecurityKey?>(null) }
    var deleteTarget by remember { mutableStateOf<MfaStatus.SecurityKey?>(null) }
    LaunchedEffect(Unit) { store.loadTwoFactor() }
    HLNavigationPage(onBack, title = localizedString("settings.security.twoFactor.title")) {
        HLPage {
            when (val state = store.twoFactor) {
                is AccountSecurityStore.TwoFactorState.Idle, is AccountSecurityStore.TwoFactorState.Loading ->
                    CenteredProgress(Modifier.padding(top = HLLayout.sectionGapBefore))
                is AccountSecurityStore.TwoFactorState.Unavailable ->
                    HLCard(localizedString("settings.security.twoFactor.title")) { WebSecurityRow(container, "settings.security.twoFactor.webLink") }
                is AccountSecurityStore.TwoFactorState.Failed -> HLCard(localizedString("settings.security.twoFactor.title")) {
                    RedLine(state.message, font = HLTextRole.prose.font)
                    HLButton(localizedString("settings.security.twoFactor.retry"), variant = HLButton.Variant.secondary) { Task { store.loadTwoFactor() } }
                }
                is AccountSecurityStore.TwoFactorState.Loaded -> {
                    TotpCard(state.status, { showEnable = true }, { showRegenerate = true }, { showDisable = true })
                    SecurityKeysCard(container, state.status, { renameTarget = it }, { deleteTarget = it })
                    store.actionError?.let { RedLine(it) }
                }
            }
        }
    }
    Sheet(showEnable, { showEnable = false }) { TotpEnableSheet(container) }
    Sheet(showDisable, { showDisable = false }) { DisableTotpSheet(container) }
    Sheet(showRegenerate, { showRegenerate = false }) { RegenerateRecoveryCodesSheet(container) }
    Sheet(renameTarget, { renameTarget = null }) { SecurityKeyRenameSheet(container, it) }
    Sheet(deleteTarget, { deleteTarget = null }) { DeleteSecurityKeySheet(container, it) }
}

@Composable
private fun TotpCard(status: MfaStatus, enable: () -> Unit, regenerate: () -> Unit, disable: () -> Unit) = HLCard(
    localizedString("settings.security.twoFactor.totp.title"), subtitle = localizedString("settings.security.twoFactor.totp.subtitle"),
) {
    if (status.totp.enabled) {
        Text(localizedString("settings.security.twoFactor.recoveryRemaining %lld", status.recoveryCodesRemaining), HLTextRole.rowSubtitle)
        HLSettingsActionRow(
            localizedString("settings.security.twoFactor.recovery.regenerate"), HLSettingsActionRow.Presents.create,
            Modifier.testTag("settings.security.twoFactor.regenerateRow"), action = regenerate,
        )
        HLSettingsActionRow(
            localizedString("settings.security.twoFactor.disable"), HLSettingsActionRow.Presents.confirm,
            Modifier.testTag("settings.security.twoFactor.disableRow"), role = HLSettingsActionRow.Role.destructive, action = disable,
        )
    } else {
        HLButton(localizedString("settings.security.twoFactor.enable"), variant = HLButton.Variant.primary, action = enable)
    }
}

@Composable
private fun SecurityKeysCard(container: AppContainer, status: MfaStatus, rename: (MfaStatus.SecurityKey) -> Unit, remove: (MfaStatus.SecurityKey) -> Unit) = HLCard(
    localizedString("settings.security.twoFactor.securityKeys.title"), subtitle = localizedString("settings.security.twoFactor.securityKeys.subtitle"),
) {
    if (status.webauthn.isEmpty()) {
        Text(localizedString("settings.security.twoFactor.securityKeys.none"), HLTextRole.rowSubtitle)
    } else {
        for (securityKey in status.webauthn) key(securityKey.id) { SecurityKeyRows(securityKey, { rename(securityKey) }, { remove(securityKey) }) }
    }
    WebSecurityRow(container, "settings.security.twoFactor.securityKeys.addLink", localizedString("settings.security.twoFactor.securityKeys.addInBrowser"))
}

@Composable
private fun SecurityKeyRows(key: MfaStatus.SecurityKey, rename: () -> Unit, remove: () -> Unit) {
    val added = SecurityKeyDateFormat.shortDate(key.createdAt)
    HLSettingsActionRow(
        localizedString("settings.security.twoFactor.securityKeys.renameNamed %@", key.name), HLSettingsActionRow.Presents.sheet,
        trailing = if (added == null) null else ({ Text(localizedString("settings.security.twoFactor.securityKeys.added %@", added), HLTextRole.footnote) }),
        action = rename,
    )
    HLSettingsActionRow(
        localizedString("settings.security.twoFactor.securityKeys.removeNamed %@", key.name), HLSettingsActionRow.Presents.confirm,
        role = HLSettingsActionRow.Role.destructive, action = remove,
    )
}

/**
 * For one of the changes to the second factor. iOS leaves the list of the
 * account aside, since it always has the passkey to offer. Here an account
 * without a password would stand before a field it cannot fill.
 */
@Composable
fun StepUpArmPicker(container: AppContainer, operation: MfaManagementOperation, hasTotp: Boolean, onElevation: suspend (ConsumableElevation) -> Unit) =
    StepUpArmPicker(
        container, requiresFresh = operation.requiresFreshFactor, hasTotp = hasTotp, proofMethods = container.accountSecurityStore.offeredProofMethods, onElevation = onElevation,
    )

/**
 * The ways to prove who holds the phone: a code of the authenticator, or the
 * password where that is enough. A passkey is offered on iOS as well; here it
 * lives in the browser, so where nothing else is left the row leads there. It
 * also stands under the password alone when the server does not say what the
 * account has: the password may be the one thing missing.
 */
@Composable
fun StepUpArmPicker(
    container: AppContainer,
    requiresFresh: Boolean,
    hasTotp: Boolean,
    proofMethods: List<String>? = null,
    onElevation: suspend (ConsumableElevation) -> Unit,
) = Column(verticalArrangement = Arrangement.spacedBy(HLSpace.md)) {
    val store = container.accountSecurityStore
    val arms = StepUpArms(requiresFresh, hasTotp, proofMethods)
    var password by remember { mutableStateOf("") }
    var totpCode by remember { mutableStateOf("") }
    var localError by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }

    fun mint(operation: suspend () -> ConsumableElevation) {
        if (busy) return
        busy = true
        localError = null
        Task {
            try {
                onElevation(operation())
            } catch (cancellation: CancellationException) {
                throw cancellation
            } catch (error: HLError) {
                localError = when {
                    error is HLError.Server && error.status == 409 -> localized("settings.security.twoFactor.stepUp.noPasskey")
                    error == HLError.Canceled -> null
                    else -> error.userFacingDescription
                }
            } catch (_: Exception) {
                localError = localized("settings.security.twoFactor.error.generic")
            } finally {
                busy = false
            }
        }
    }

    if (arms.nothingInApp) {
        // An account with a passkey has more than a security key; the app just cannot ask for it.
        val onlyKey = requiresFresh && proofMethods?.contains("passkey") == false
        Text(localizedString(if (onlyKey) "stepUp.record.securityKeyOnly" else "stepUp.record.noProofInApp"), HLTextRole.rowSubtitle)
        WebSecurityRow(container, "settings.security.twoFactor.stepUp.webLink")
    }
    if (arms.totp) {
        PlateField(localizedString("settings.security.twoFactor.stepUp.totpLabel"), totpCode, { totpCode = it }, PlateKind.code)
        HLButton(
            localizedString("settings.security.twoFactor.stepUp.totpSubmit"), variant = HLButton.Variant.secondary, isLoading = busy,
            enabled = !busy && totpCode.isNotEmpty(),
        ) { mint { store.mintTotp(code = totpCode) } }
    }
    if (arms.password) {
        PlateField(localizedString("settings.security.twoFactor.stepUp.passwordLabel"), password, { password = it }, PlateKind.password)
        HLButton(
            localizedString("settings.security.twoFactor.stepUp.passwordSubmit"), variant = HLButton.Variant.secondary, isLoading = busy,
            enabled = !busy && password.isNotEmpty(),
        ) { mint { store.mintPassword(password = password) } }
    }
    if (arms.password && !arms.totp && proofMethods == null) WebSecurityRow(container, "settings.security.twoFactor.stepUp.webLink")
    localError?.let { RedLine(it) }
}

// inlined: ProgressView: CenteredProgress
// inlined: codeField, secureField: PlateField
// inlined: PickerError, verbatim, errorText: a text either way here
// inlined: arms: the first line of StepUpArmPicker
// omitted: mintPasskey, settings_security_twofactor_stepup_passkey, settings_security_twofactor_stepup_freshonweb: a passkey is used in the browser, see AccountSecurityBodies.kt; the sentence beside it goes with it
// inlined: settings_security_web_manage: WebSecurityRow
// inlined: HLSpace.md 1 of 3, HLSpace.xs 1 of 2, HLRadius.sm 0 of 1: PlateField is the field for the code and for the password
// inlined: font hlCaption 1 of 4: RedLine and the label of PlateField, whose role is this style
// omitted: role footnote 1 of 2: beside the passkey, which is used in the browser
