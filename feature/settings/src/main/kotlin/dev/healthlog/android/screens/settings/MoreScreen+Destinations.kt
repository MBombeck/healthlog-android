package dev.healthlog.android.screens.settings

import androidx.compose.runtime.Composable
import dev.healthlog.android.designsystem.HLNavigationPage
import dev.healthlog.android.designsystem.LocalDismiss
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.screens.notifications.MeasurementRemindersScreen
import dev.healthlog.android.screens.notifications.ReminderLogScreen
import dev.healthlog.android.screens.settings.sub.CoachConversationsScreen
import dev.healthlog.android.screens.settings.sub.CoachMemoryScreen
import dev.healthlog.android.screens.settings.sub.ImportDataScreen
import dev.healthlog.android.screens.settings.sub.IntegrationRouteDestination
import dev.healthlog.android.screens.settings.sub.MedicalSourcesScreen
import dev.healthlog.android.screens.settings.sub.SettingsAIScreen
import dev.healthlog.android.screens.settings.sub.SettingsAboutMeScreen
import dev.healthlog.android.screens.settings.sub.SettingsAboutScreen
import dev.healthlog.android.screens.settings.sub.SettingsAccountScreen
import dev.healthlog.android.screens.settings.sub.SettingsAdvancedScreen
import dev.healthlog.android.screens.settings.sub.SettingsApiTokensScreen
import dev.healthlog.android.screens.settings.sub.SettingsCoachScreen
import dev.healthlog.android.screens.settings.sub.SettingsDashboardScreen
import dev.healthlog.android.screens.settings.sub.SettingsExportScreen
import dev.healthlog.android.screens.settings.sub.SettingsHealthScoreScreen
import dev.healthlog.android.screens.settings.sub.SettingsIntegrationsScreen
import dev.healthlog.android.screens.settings.sub.SettingsLicensesScreen
import dev.healthlog.android.screens.settings.sub.SettingsMcpScreen
import dev.healthlog.android.screens.settings.sub.SettingsModulesScreen
import dev.healthlog.android.screens.settings.sub.SettingsNotificationsScreen
import dev.healthlog.android.screens.settings.sub.SettingsServerScreen
import dev.healthlog.android.screens.settings.sub.SettingsSourcesScreen
import dev.healthlog.android.screens.settings.sub.SettingsVendorMonitorScreen
import dev.healthlog.android.screens.settings.sub.SourcePriorityEditorScreen
import dev.healthlog.android.stores.AppContainer
import dev.healthlog.android.stores.MoreRoute
import dev.healthlog.android.stores.SettingsIntegrationRoute
import dev.healthlog.android.stores.SettingsRoute

/** `.hlMoreDestinations()`: the page behind every value the stack of the More tab can hold. */
@Composable
fun HlMoreDestinations(route: Any, container: AppContainer) {
    val onBack = LocalDismiss.current
    when (route) {
        is SettingsRoute -> SettingsRouteDestination(route, container, onBack)
        is SettingsIntegrationRoute -> IntegrationRouteDestination(route.route, container, onBack)
        MoreRoute.medicalSources -> MedicalSourcesScreen(onBack)
        else -> error("no page for $route")
    }
}

@Composable
private fun SettingsRouteDestination(route: SettingsRoute, container: AppContainer, onBack: () -> Unit) = when (route) {
    SettingsRoute.root -> SettingsScreen(container, onBack)
    SettingsRoute.account -> SettingsAccountScreen(container, onBack)
    SettingsRoute.dashboard -> SettingsDashboardScreen(container, onBack)
    SettingsRoute.integrations -> SettingsIntegrationsScreen(container, onBack)
    SettingsRoute.mcp -> SettingsMcpScreen(container, onBack)
    SettingsRoute.apiTokens -> SettingsApiTokensScreen(container, onBack)
    SettingsRoute.sources -> SettingsSourcesScreen(container, onBack)
    SettingsRoute.assistant -> SettingsAIScreen(container, onBack)
    SettingsRoute.coach -> SettingsCoachScreen(container, onBack)
    SettingsRoute.coachMemory -> CoachMemoryScreen(container, onBack)
    SettingsRoute.coachConversations -> HLNavigationPage(onBack, title = localizedString("Past conversations")) { CoachConversationsScreen(container) }
    SettingsRoute.aboutMe -> SettingsAboutMeScreen(container, onBack)
    SettingsRoute.vendorMonitor -> SettingsVendorMonitorScreen(openHealthAccess = { container.appRouter.morePath += SettingsRoute.appleHealthDetail }, onBack)
    SettingsRoute.shareLinks -> error("the shell opens it: its page stands beside the coach")
    SettingsRoute.serverSync -> SettingsServerScreen(container, onBack)
    SettingsRoute.export -> SettingsExportScreen(container, onBack)
    SettingsRoute.healthScore -> SettingsHealthScoreScreen(container, onBack)
    SettingsRoute.modules -> SettingsModulesScreen(container, onBack)
    SettingsRoute.advanced -> SettingsAdvancedScreen(container, onBack)
    SettingsRoute.about -> SettingsAboutScreen(container, onBack)
    SettingsRoute.notifications -> SettingsNotificationsScreen(container, onBack)
    SettingsRoute.checkups -> MeasurementRemindersScreen(container, onBack)
    SettingsRoute.reminderLog -> ReminderLogScreen(container, onBack)
    SettingsRoute.security -> SettingsSecurityScreen(container, onBack)
    SettingsRoute.passkeys -> PasskeyManagementScreen(container, onBack)
    SettingsRoute.twoFactor -> TwoFactorManagementScreen(container, onBack)
    SettingsRoute.sessions -> SessionsScreen(container, onBack)
    SettingsRoute.serverAccessHeaders -> error("the shell opens it: its editor belongs to the sign-in")
    SettingsRoute.appleHealthDetail -> error("the shell opens it: only a page of the app can put the questions to the phone")
    SettingsRoute.insightsCustomization -> error("the shell opens it: its page belongs to the insights")
    SettingsRoute.sourcePriorityEditor -> SourcePriorityEditorScreen(container, onBack)
    SettingsRoute.dashboardCustomization -> DashboardCustomizationScreen(container, onBack)
    SettingsRoute.importData -> ImportDataScreen(container, onBack)
    SettingsRoute.licenses -> SettingsLicensesScreen(onBack)
}

// omitted: destination: `route`
// omitted: MoreDestinations, MoreRouteDestination, SidebarDestinationScreen: one function here; the other values open in the browser, see WebArea
// inlined: ServerAccessHeadersScreen, AppleHealthIntegrationDetailScreen: the shell opens them, see AuthenticatedShell
// omitted: SettingsNotificationsScreen, SettingsAppleHealthImportScreen, MeasurementRemindersScreen, CycleScreen: pages of areas that are not here yet
