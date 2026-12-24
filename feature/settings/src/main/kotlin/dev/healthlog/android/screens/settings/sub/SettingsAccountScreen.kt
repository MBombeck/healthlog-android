package dev.healthlog.android.screens.settings.sub

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.testTag
import dev.healthlog.android.designsystem.HLCard
import dev.healthlog.android.designsystem.HLCardLayout
import dev.healthlog.android.designsystem.HLNavigationPage
import dev.healthlog.android.designsystem.HLPage
import dev.healthlog.android.designsystem.HLSettingsActionRow
import dev.healthlog.android.designsystem.HlLogoutConfirmation
import dev.healthlog.android.designsystem.LogoutConfirmationState
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.screens.onboarding.SetupCardShowAgainRow
import dev.healthlog.android.screens.settings.MoreScreen
import dev.healthlog.android.screens.settings.WebArea
import dev.healthlog.android.screens.settings.open
import dev.healthlog.android.stores.AppContainer
import dev.healthlog.android.util.Task

/** The account itself, and under it what ends it: signing out first, deleting last. */
@Composable
fun SettingsAccountScreen(container: AppContainer, onBack: () -> Unit) {
    val logoutConfirmation = remember { LogoutConfirmationState() }
    val openURL = LocalUriHandler.current
    val server = container.configuredServer
    HLNavigationPage(onBack, title = localizedString("Account")) {
        HLPage {
            HLCard(layout = HLCardLayout.rows) {
                HLSettingsActionRow(
                    localizedString("Profile"), HLSettingsActionRow.Presents.external, Modifier.testTag("settings.account.profileRow"),
                    icon = "person.crop.circle.fill", subtitle = localizedString("Display name, date of birth, height, time zone."),
                ) { openURL.open(WebArea.settingsAccount, server) }
                HLSettingsActionRow(
                    localizedString("settings.security.title"), HLSettingsActionRow.Presents.external, Modifier.testTag("settings.account.securityRow"),
                    icon = "lock.shield.fill", subtitle = localizedString("settings.security.subtitle"),
                ) { openURL.open(WebArea.settingsSecurity, server) }
                val setup = container.setupStore
                if (setup.canShowCardAgain) {
                    SetupCardShowAgainRow(isWorking = setup.isDismissing, failed = setup.dismissFailure != null) { Task { setup.setCardDismissed(false) } }
                }
            }
            HLCard(layout = HLCardLayout.rows) {
                val signOut = MoreScreen.Layout.signOutRow
                HLSettingsActionRow(
                    localizedString(signOut.title), HLSettingsActionRow.Presents.confirm, Modifier.testTag(signOut.accessibilityIdentifier),
                    icon = signOut.icon, subtitle = signOut.subtitle?.let { localizedString(it) }, role = HLSettingsActionRow.Role.destructive,
                    enabled = !logoutConfirmation.isSigningOut, action = logoutConfirmation::request,
                )
                HLSettingsActionRow(
                    localizedString("resetData.title"), HLSettingsActionRow.Presents.external, Modifier.testTag("settings.account.resetDataRow"),
                    icon = "arrow.counterclockwise", subtitle = localizedString("settings.account.resetData.rowSubtitle"),
                    role = HLSettingsActionRow.Role.destructive,
                ) { openURL.open(WebArea.settingsAdvanced, server) }
                val delete = MoreScreen.Layout.deleteAccountRow
                HLSettingsActionRow(
                    localizedString(delete.title), HLSettingsActionRow.Presents.external, Modifier.testTag(delete.accessibilityIdentifier),
                    icon = delete.icon, subtitle = delete.subtitle?.let { localizedString(it) }, role = HLSettingsActionRow.Role.destructive,
                ) { openURL.open(WebArea.settingsAdvanced, server) }
            }
        }
    }
    HlLogoutConfirmation(logoutConfirmation) { container.authStore.logout() }
}

// omitted: sheet, t_delete_account_a2e2, resetdata_navtitle, showDeleteConfirmation, showResetDataConfirmation, showEditProfile: these pages open in the browser until they are transferred
// omitted: routesByValue, showsIrreversibleActions: for the sheet of the start page, which is not there yet
// inlined: showSetupCardRow: SetupCardShowAgainRow
// omitted: securityRow: the parts above, in the same order
// inlined: accountCard, lifecycleCard, profileRow, signOutRow, resetDataRow, deleteAccountRow: the parts above, in the same order
// omitted: HLSheetScaffold, DeleteAccountScreen, ResetDataScreen, EditProfileSheet: open in the browser until the settings package comes
