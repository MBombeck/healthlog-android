package dev.healthlog.android.screens.settings.sub

import androidx.compose.runtime.Composable
import dev.healthlog.android.screens.notifications.NotificationsRoutes
import dev.healthlog.android.screens.notifications.NotificationsScreen
import dev.healthlog.android.stores.AppContainer
import dev.healthlog.android.stores.SettingsRoute

/** The notifications as a page of the settings. */
@Composable
fun SettingsNotificationsScreen(container: AppContainer, onBack: () -> Unit) {
    NotificationsScreen(
        container,
        NotificationsRoutes(
            onBack = onBack,
            openLog = { container.appRouter.morePath += SettingsRoute.reminderLog },
            openReminders = { container.appRouter.morePath += SettingsRoute.checkups },
        ),
    )
}
