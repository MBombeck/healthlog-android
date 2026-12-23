package dev.healthlog.android.screens.settings

import androidx.compose.runtime.Composable
import dev.healthlog.android.designsystem.LocalDismiss
import dev.healthlog.android.screens.notifications.ReminderLogScreen
import dev.healthlog.android.screens.settings.sub.MedicalSourcesScreen
import dev.healthlog.android.screens.settings.sub.SettingsAboutScreen
import dev.healthlog.android.screens.settings.sub.SettingsAccountScreen
import dev.healthlog.android.screens.settings.sub.SettingsNotificationsScreen
import dev.healthlog.android.stores.AppContainer
import dev.healthlog.android.stores.MoreRoute
import dev.healthlog.android.stores.SettingsRoute

/** `.hlMoreDestinations()`: the page behind every value the stack of the More tab can hold. */
@Composable
fun HlMoreDestinations(route: Any, container: AppContainer) {
    val onBack = LocalDismiss.current
    when (route) {
        SettingsRoute.root -> SettingsScreen(container, onBack)
        SettingsRoute.account -> SettingsAccountScreen(container, onBack)
        SettingsRoute.about -> SettingsAboutScreen(container, onBack)
        SettingsRoute.notifications -> SettingsNotificationsScreen(container, onBack)
        SettingsRoute.reminderLog -> ReminderLogScreen(container, onBack)
        MoreRoute.medicalSources -> MedicalSourcesScreen(onBack)
        else -> error("no page for $route")
    }
}

// omitted: destination: `route`
// omitted: MoreDestinations, MoreRouteDestination, SettingsRouteDestination, SidebarDestinationScreen: one function here; the other values open in the browser, see WebArea
