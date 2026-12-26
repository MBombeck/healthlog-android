package dev.healthlog.android.screens.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.testTag
import dev.healthlog.android.designsystem.HLButton
import dev.healthlog.android.designsystem.HLCard
import dev.healthlog.android.designsystem.HLCardLayout
import dev.healthlog.android.designsystem.HLNavigationPage
import dev.healthlog.android.designsystem.HLPage
import dev.healthlog.android.designsystem.HLSettingsActionRow
import dev.healthlog.android.designsystem.HLSettingsRowValueText
import dev.healthlog.android.designsystem.HLSpace
import dev.healthlog.android.designsystem.HLTextRole
import dev.healthlog.android.designsystem.LocalNavigationPath
import dev.healthlog.android.designsystem.ProgressView
import dev.healthlog.android.designsystem.Sheet
import dev.healthlog.android.designsystem.Text
import dev.healthlog.android.designsystem.font
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.models.auth.MfaStatus
import dev.healthlog.android.stores.AccountSecurityStore
import dev.healthlog.android.stores.AppContainer
import dev.healthlog.android.stores.SettingsRoute
import dev.healthlog.android.util.Task
import dev.healthlog.android.util.absoluteString

/** How the account is kept safe: password, passkeys, second factor, and where it is signed in. */
@Composable
fun SettingsSecurityScreen(container: AppContainer, onBack: () -> Unit) {
    val store = container.accountSecurityStore
    val path = LocalNavigationPath.current
    var showChangePassword by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(Unit) { store.loadTwoFactor() }
    HLNavigationPage(onBack, title = localizedString("settings.security.title")) {
        HLPage {
            HLCard(layout = HLCardLayout.rows) {
                HLSettingsActionRow(
                    localizedString("settings.security.password.cta"), HLSettingsActionRow.Presents.sheet, Modifier.testTag("settings.security.changePasswordRow"),
                ) { showChangePassword = true }
                HLSettingsActionRow(
                    localizedString("settings.passkeys.title"), HLSettingsActionRow.Presents.push, Modifier.testTag("settings.security.passkeysRow"),
                ) { path?.add(SettingsRoute.passkeys) }
                (store.twoFactor as? AccountSecurityStore.TwoFactorState.Loaded)?.let { TwoFactorRow(it.status) { path?.add(SettingsRoute.twoFactor) } }
                HLSettingsActionRow(localizedString("sessions.title"), HLSettingsActionRow.Presents.push, Modifier.testTag("settings.security.sessionsRow")) {
                    path?.add(SettingsRoute.sessions)
                }
            }
            if (store.twoFactor !is AccountSecurityStore.TwoFactorState.Loaded) {
                HLCard(localizedString("settings.security.twoFactor.title")) { TwoFactorContent(container, store) }
            }
        }
    }
    Sheet(showChangePassword, { showChangePassword = false }) { ChangePasswordSheet(container) }
}

@Composable
private fun TwoFactorRow(status: MfaStatus, open: () -> Unit) = HLSettingsActionRow(
    localizedString("settings.security.twoFactor.title"), HLSettingsActionRow.Presents.push, Modifier.testTag("settings.security.twoFactorManageRow"),
    subtitle = if (status.totp.enabled) localizedString("settings.security.twoFactor.recoveryRemaining %lld", status.recoveryCodesRemaining) else null,
    trailing = {
        HLSettingsRowValueText(localizedString(if (status.totp.enabled) "settings.security.twoFactor.state.on" else "settings.security.twoFactor.state.off"))
    },
    action = open,
)

/** While the state is on its way, when the server is too old, and when the question failed. */
@Composable
private fun TwoFactorContent(container: AppContainer, store: AccountSecurityStore) = when (val state = store.twoFactor) {
    is AccountSecurityStore.TwoFactorState.Idle, is AccountSecurityStore.TwoFactorState.Loading -> Row(
        Modifier.fillMaxWidth().testTag("settings.security.twoFactorNote"), Arrangement.spacedBy(HLSpace.sm), Alignment.CenterVertically,
    ) {
        ProgressView()
        Text(localizedString("settings.security.twoFactor.loading"), HLTextRole.factLabel)
    }
    is AccountSecurityStore.TwoFactorState.Unavailable -> WebSecurityRow(container, "settings.security.webLink")
    is AccountSecurityStore.TwoFactorState.Failed -> {
        RedLine(state.message, Modifier.testTag("settings.security.twoFactorNote"), HLTextRole.prose.font)
        HLButton(localizedString("settings.security.twoFactor.retry"), variant = HLButton.Variant.secondary) { Task { store.loadTwoFactor() } }
    }
    is AccountSecurityStore.TwoFactorState.Loaded -> Unit
}

/** The same page of the person's own server, wherever the app leaves something to the browser. */
@Composable
internal fun WebSecurityRow(container: AppContainer, identifier: String, title: String = localizedString("settings.security.web.manage")) {
    val openURL = LocalUriHandler.current
    HLSettingsActionRow(title, HLSettingsActionRow.Presents.external, Modifier.testTag(identifier)) {
        container.configuredServer.accountSecurityURL?.let { openURL.openUri(it.absoluteString) }
    }
}

// inlined: AccountSecurityWebLink, url: WebSecurityRow
// inlined: SessionsScreen, PasskeyManagementScreen, TwoFactorManagementScreen: pushed as routes, HlMoreDestinations opens them
// omitted: routesByValue: every page is pushed as a value here
// omitted: statusLine, settings_security_twofactor_manage, settings_security_twofactor_on, settings_security_twofactor_off: a loaded state is a row of the card above, on iOS too; this part is never drawn there
// omitted: HLButton: false: the retry above
