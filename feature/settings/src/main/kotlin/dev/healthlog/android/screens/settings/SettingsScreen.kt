package dev.healthlog.android.screens.settings

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.snapshots.SnapshotStateList
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.UriHandler
import androidx.compose.ui.platform.testTag
import dev.healthlog.android.designsystem.HLForm
import dev.healthlog.android.designsystem.HLNavigationPage
import dev.healthlog.android.designsystem.HLSettingsActionRow
import dev.healthlog.android.designsystem.HlErrorBannerOverlay
import dev.healthlog.android.designsystem.LocalNavigationPath
import dev.healthlog.android.designsystem.Section
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.services.ConfiguredServerSnapshot
import dev.healthlog.android.stores.AppContainer
import dev.healthlog.android.stores.SettingsRoute
import dev.healthlog.android.util.RawRepresentable
import dev.healthlog.android.util.Task

/** The settings as a list. The notifications open in the browser until their page is here. */
@Composable
fun SettingsScreen(container: AppContainer, onBack: () -> Unit) = HLNavigationPage(onBack, title = localizedString("Settings")) {
    val openURL = LocalUriHandler.current
    val path = LocalNavigationPath.current
    val store = container.settingsStore
    val refresh: suspend () -> Unit = {
        store.load()
        container.aiProviderStore.load()
    }
    LaunchedEffect(Unit) {
        if (store.profile == null) store.load()
        if (container.aiProviderStore.config == null) container.aiProviderStore.load()
    }
    HlErrorBannerOverlay(store.error ?: container.aiProviderStore.error, retry = { Task { refresh() } }) {
        SettingsRefresh(refresh) {
            HLForm {
                Section {
                    for (row in HubRow.entries) {
                        HLSettingsActionRow(
                            localizedString(row.title), row.destination.presents, Modifier.testTag(row.accessibilityIdentifier), icon = row.icon, subtitle = localizedString(row.subtitle),
                        ) { row.destination.follow(path, openURL, container.configuredServer) }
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
    dashboard("dashboard", "paintpalette.fill", "Appearance", "Tiles, rings, Insights layout", Destination.Page(SettingsRoute.dashboard)),
    integrations("integrations", "link.circle.fill", "Integrations", "Apple Health, Withings, WHOOP, Oura", Destination.Page(SettingsRoute.integrations)),
    mcp("mcp", "powerplug.fill", "MCP connector", "Connected assistants, tokens", Destination.Page(SettingsRoute.mcp)),
    apiTokens("apiTokens", "key.fill", "API tokens", "See and revoke API access", Destination.Page(SettingsRoute.apiTokens)),
    sources("sources", "square.stack.3d.up", "Source priority", "Which source wins per metric", Destination.Page(SettingsRoute.sources)),
    ai("ai", "sparkles", "Assistant", "Coach, trend hints, AI provider", Destination.Page(SettingsRoute.assistant)),
    serverSync("serverSync", "server.rack", "Server & sync", "Connection, region, server version", Destination.Page(SettingsRoute.serverSync)),
    export("export", "square.and.arrow.down.fill", "Export", "Full backup, CSV per area", Destination.Page(SettingsRoute.export)),
    healthScore("healthScore", "slider.horizontal.3", "Health Score", "Which pillars count", Destination.Page(SettingsRoute.healthScore)),
    modules("modules", "square.grid.2x2.fill", "Modules", "Which features are on", Destination.Page(SettingsRoute.modules)),
    advanced("advanced", "lock.shield.fill", "Privacy & Security", "Biometric app lock", Destination.Page(SettingsRoute.advanced)),
    about("about", "info.circle.fill", "About this app", "Version, privacy policy, docs", Destination.Page(SettingsRoute.about)),
    ;

    val id: String
        get() = rawValue

    val accessibilityIdentifier: String
        get() = "settings.hub.$rawValue"

    /** Where a row leads: a page of the app by its value on the stack, or the same page of the person's own server. */
    internal sealed interface Destination {
        data class Page(val route: Any) : Destination
        data class Web(val area: WebArea) : Destination

        val presents: HLSettingsActionRow.Presents
            get() = if (this is Page) HLSettingsActionRow.Presents.push else HLSettingsActionRow.Presents.external
    }
}

internal fun HubRow.Destination.follow(path: SnapshotStateList<Any>?, openURL: UriHandler, server: ConfiguredServerSnapshot) = when (this) {
    is HubRow.Destination.Page -> {
        path?.add(route)
        Unit
    }
    is HubRow.Destination.Web -> openURL.open(area, server)
}

// omitted: devices, siri, t_devices_4ba5, t_siri_shortcuts_dc3a, t_paired_devices_add_new_feaa, t_voice_logging_phrases_automations_728d: Bluetooth devices and Siri are not part of the first version
// omitted: hkReadiness: Health Connect says on its own page how it stands
// omitted: notificationAuthorizationStatus, notificationsCalloutSection, notificationsCalloutTitle: the page of the medications says what keeps a reminder from coming, and the notifications page has the way out
// omitted: notificationsCalloutAction, notificationsCalloutSubtitle, runNotificationsCalloutAction: the page of the medications says what keeps a reminder from coming, and the notifications page has the way out
// omitted: refreshNotificationStatus: the page of the medications says what keeps a reminder from coming, and the notifications page has the way out
// inlined: hubSection, HLSettingsRow: one function draws each row, HLSettingsActionRow
// inlined: refreshTick, haptic, refresh, hlRefresh: SettingsRefresh
// inlined: refreshError: the parameter of the banner
// inlined: SettingsAccountScreen, SettingsAboutScreen, SettingsNotificationsScreen, SettingsIntegrationsScreen: pushed as routes, HlMoreDestinations opens them
// inlined: SettingsMcpScreen, SettingsApiTokensScreen, SettingsDashboardScreen, SettingsSourcesScreen, SettingsAIScreen: pushed as routes, HlMoreDestinations opens them
// inlined: SettingsServerScreen, SettingsExportScreen, SettingsHealthScoreScreen, SettingsModulesScreen: pushed as routes, HlMoreDestinations opens them
// inlined: SettingsAdvancedScreen: pushed as routes, HlMoreDestinations opens them
// omitted: SettingsDevicesScreen, SettingsSiriShortcutsScreen: not part of the first version, or in the browser
