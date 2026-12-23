package dev.healthlog.android.screens.settings.sub

import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalUriHandler
import dev.healthlog.android.screens.notifications.NotificationsRoutes
import dev.healthlog.android.screens.notifications.NotificationsScreen
import dev.healthlog.android.screens.settings.WebArea
import dev.healthlog.android.screens.settings.open
import dev.healthlog.android.stores.AppContainer
import dev.healthlog.android.stores.SettingsRoute

/** The notifications as a page of the settings. */
@Composable
fun SettingsNotificationsScreen(container: AppContainer, onBack: () -> Unit) {
    val openURL = LocalUriHandler.current
    NotificationsScreen(
        container,
        NotificationsRoutes(
            onBack = onBack,
            openLog = { container.appRouter.morePath += SettingsRoute.reminderLog },
            openWeb = { openURL.open(WebArea.settingsNotifications, container.configuredServer) },
        ),
    )
}
