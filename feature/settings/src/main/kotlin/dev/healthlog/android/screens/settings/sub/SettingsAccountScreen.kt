package dev.healthlog.android.screens.settings.sub

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.testTag
import dev.healthlog.android.designsystem.HLCard
import dev.healthlog.android.designsystem.HLCardLayout
import dev.healthlog.android.designsystem.HLNavigationPage
import dev.healthlog.android.designsystem.HLPage
import dev.healthlog.android.designsystem.HLSettingsActionRow
import dev.healthlog.android.designsystem.HlLogoutConfirmation
import dev.healthlog.android.designsystem.LocalNavigationPath
import dev.healthlog.android.designsystem.LogoutConfirmationState
import dev.healthlog.android.designsystem.Sheet
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.repositories.managesProfiles
import dev.healthlog.android.screens.onboarding.SetupCardShowAgainRow
import dev.healthlog.android.screens.personalsettings.EditProfileSheet
import dev.healthlog.android.screens.settings.DeleteAccountScreen
import dev.healthlog.android.screens.settings.MoreScreen
import dev.healthlog.android.screens.settings.ResetDataScreen
import dev.healthlog.android.stores.AppContainer
import dev.healthlog.android.stores.SettingsRoute
import dev.healthlog.android.util.Task
import dev.healthlog.android.util.absoluteString

/** The account itself, and under it what ends it: signing out first, deleting last. */
@Composable
fun SettingsAccountScreen(container: AppContainer, onBack: () -> Unit) {
    val logoutConfirmation = remember { LogoutConfirmationState() }
    val path = LocalNavigationPath.current
    val openURL = LocalUriHandler.current
    // The card may have been hidden in the browser or on another device since the start.
    LaunchedEffect(Unit) { container.setupStore.refresh() }
    // The account the app was started with knows its name only, so the page asks.
    var managesProfiles by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(Unit) { container.api.managesProfiles()?.let { managesProfiles = it } }
    var showEditProfile by rememberSaveable { mutableStateOf(false) }
    var showResetDataConfirmation by rememberSaveable { mutableStateOf(false) }
    var showDeleteConfirmation by rememberSaveable { mutableStateOf(false) }
    HLNavigationPage(onBack, title = localizedString("Account")) {
        HLPage {
            HLCard(layout = HLCardLayout.rows) {
                HLSettingsActionRow(
                    localizedString("Profile"), HLSettingsActionRow.Presents.sheet, Modifier.testTag("settings.account.profileRow"),
                    icon = "person.crop.circle.fill", subtitle = localizedString("Display name, date of birth, height, time zone."),
                ) { showEditProfile = true }
                HLSettingsActionRow(
                    localizedString("settings.security.title"), HLSettingsActionRow.Presents.push, Modifier.testTag("settings.account.securityRow"),
                    icon = "lock.shield.fill", subtitle = localizedString("settings.security.subtitle"),
                ) { path?.add(SettingsRoute.security) }
                if (managesProfiles) {
                    HLSettingsActionRow(
                        localizedString("settings.account.managedProfiles"), HLSettingsActionRow.Presents.external,
                        Modifier.testTag("settings.account.managedProfilesRow"),
                        icon = "figure.2.and.child.holdinghands", subtitle = localizedString("settings.passkeys.web.link"),
                    ) { container.configuredServer.managedProfilesURL?.let { openURL.openUri(it.absoluteString) } }
                }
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
                    localizedString("resetData.title"), HLSettingsActionRow.Presents.confirm, Modifier.testTag("settings.account.resetDataRow"),
                    icon = "arrow.counterclockwise", subtitle = localizedString("settings.account.resetData.rowSubtitle"),
                    role = HLSettingsActionRow.Role.destructive,
                ) { showResetDataConfirmation = true }
                val delete = MoreScreen.Layout.deleteAccountRow
                HLSettingsActionRow(
                    localizedString(delete.title), HLSettingsActionRow.Presents.confirm, Modifier.testTag(delete.accessibilityIdentifier),
                    icon = delete.icon, subtitle = delete.subtitle?.let { localizedString(it) }, role = HLSettingsActionRow.Role.destructive,
                ) { showDeleteConfirmation = true }
            }
        }
    }
    Sheet(showEditProfile, { showEditProfile = false }) { EditProfileSheet(container) }
    Sheet(showResetDataConfirmation, { showResetDataConfirmation = false }) { ResetDataScreen(container) }
    Sheet(showDeleteConfirmation, { showDeleteConfirmation = false }) { DeleteAccountScreen(container) }
    HlLogoutConfirmation(logoutConfirmation) { container.authStore.logout() }
}

// omitted: routesByValue, showsIrreversibleActions: for the sheet of the start page, which is not there yet
// inlined: showSetupCardRow: SetupCardShowAgainRow
// inlined: accountCard, lifecycleCard, profileRow, securityRow, signOutRow, resetDataRow, deleteAccountRow: the parts above, in the same order
// inlined: HLSheetScaffold, t_delete_account_a2e2, resetdata_navtitle, SettingsSecurityScreen: each sheet brings its frame along, and the security page is a route
// inlined: hlSubpageTitle: the title of the page
