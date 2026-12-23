package dev.healthlog.android.screens.settings

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.testTag
import dev.healthlog.android.designsystem.HLForm
import dev.healthlog.android.designsystem.HLNavigationPage
import dev.healthlog.android.designsystem.HLSettingsActionRow
import dev.healthlog.android.designsystem.Section
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.stores.AppContainer
import dev.healthlog.android.stores.SettingsRoute
import dev.healthlog.android.util.RawRepresentable

/** The settings as a list. A page this app does not have yet opens in the browser. */
@Composable
fun SettingsScreen(container: AppContainer, onBack: () -> Unit) = HLNavigationPage(onBack, title = localizedString("Settings")) {
    val openURL = LocalUriHandler.current
    LaunchedEffect(Unit) { if (container.settingsStore.profile == null) container.settingsStore.load() }
    HLForm {
        Section {
            for (row in HubRow.entries) {
                val destination = row.destination
                HLSettingsActionRow(
                    localizedString(row.title),
                    if (destination is HubRow.Destination.Page) HLSettingsActionRow.Presents.push else HLSettingsActionRow.Presents.external,
                    Modifier.testTag(row.accessibilityIdentifier), icon = row.icon, subtitle = localizedString(row.subtitle),
                ) {
                    when (destination) {
                        is HubRow.Destination.Page -> container.appRouter.morePath += destination.route
                        is HubRow.Destination.Web -> openURL.open(destination.area, container.configuredServer)
                    }
                }
            }
        }
    }
}

/** The rows of the hub, in the order they are used. [title] and [subtitle] are keys of the catalogue. */
enum class HubRow(override val rawValue: String, val icon: String, val title: String, val subtitle: String, internal val destination: Destination) : RawRepresentable {
    account("account", "person.crop.circle.fill", "Account", "Profile, passkeys", Destination.Page(SettingsRoute.account)),
    notifications("notifications", "bell.fill", "Notifications", "Reminders, channels, delivery", Destination.Page(SettingsRoute.notifications)),
    dashboard("dashboard", "paintpalette.fill", "Appearance", "Tiles, rings, Insights layout", Destination.Web(WebArea.settingsLayout)),
    integrations("integrations", "link.circle.fill", "Integrations", "Apple Health, Withings, WHOOP, Oura", Destination.Web(WebArea.settingsIntegrations)),
    mcp("mcp", "powerplug.fill", "MCP connector", "Connected assistants, tokens", Destination.Web(WebArea.settingsMcp)),
    apiTokens("apiTokens", "key.fill", "API tokens", "See and revoke API access", Destination.Web(WebArea.settingsApi)),
    sources("sources", "square.stack.3d.up", "Source priority", "Which source wins per metric", Destination.Web(WebArea.settingsSources)),
    ai("ai", "sparkles", "Assistant", "Coach, trend hints, AI provider", Destination.Web(WebArea.settingsAi)),
    export("export", "square.and.arrow.down.fill", "Export", "Full backup, CSV per area", Destination.Web(WebArea.settingsExport)),
    healthScore("healthScore", "slider.horizontal.3", "Health Score", "Which pillars count", Destination.Web(WebArea.settingsScore)),
    modules("modules", "square.grid.2x2.fill", "Modules", "Which features are on", Destination.Web(WebArea.settingsModules)),
    about("about", "info.circle.fill", "About this app", "Version, privacy policy, docs", Destination.Page(SettingsRoute.about)),
    ;

    val id: String
        get() = rawValue

    val accessibilityIdentifier: String
        get() = "settings.hub.$rawValue"

    internal sealed interface Destination {
        data class Page(val route: SettingsRoute) : Destination
        data class Web(val area: WebArea) : Destination
    }
}

// omitted: devices, siri, t_devices_4ba5, t_siri_shortcuts_dc3a, t_paired_devices_add_new_feaa, t_voice_logging_phrases_automations_728d: Bluetooth devices and Siri are not part of the first version
// omitted: serverSync, advanced, t_server_sync_06ec, t_privacy_security_5ae2, t_connection_region_server_version_6aa6, t_biometric_app_lock_008a: the server and the lock of the app are settings of this device, the browser has no page for them; they come with their screens
// omitted: hkReadiness, aiProviderStore, notificationAuthorizationStatus, notificationsCalloutSection, notificationsCalloutTitle, notificationsCalloutAction, notificationsCalloutSubtitle, runNotificationsCalloutAction, refreshNotificationStatus: the page of the medications says what keeps a reminder from coming, and the notifications page has the way out
// inlined: hubSection, HLSettingsRow: one function draws each row, HLSettingsActionRow
// omitted: refreshTick, refreshError, haptic, hlErrorBannerOverlay: nothing on this page is loaded
// inlined: refresh: nothing on this page is loaded
// inlined: SettingsAccountScreen, SettingsAboutScreen, SettingsNotificationsScreen: pushed as routes, HlMoreDestinations opens them
// omitted: SettingsIntegrationsScreen, SettingsDevicesScreen, SettingsSiriShortcutsScreen, SettingsMcpScreen, SettingsApiTokensScreen: open in the browser or are not part of the first version
// omitted: SettingsDashboardScreen, SettingsSourcesScreen, SettingsAIScreen, SettingsServerScreen, SettingsExportScreen, SettingsHealthScoreScreen, SettingsModulesScreen, SettingsAdvancedScreen: the same
