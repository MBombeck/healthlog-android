package dev.healthlog.android.screens.settings

import androidx.compose.ui.platform.UriHandler
import dev.healthlog.android.stores.AppContainer
import dev.healthlog.android.stores.AppRouter
import dev.healthlog.android.stores.SettingsRoute

/** Leads to what [row] of the settings opens, from anywhere in the app. The way back goes over the settings. */
fun AppContainer.openSettings(row: HubRow, openURL: UriHandler) {
    when (val destination = row.destination) {
        is HubRow.Destination.Page -> {
            appRouter.morePath.clear()
            appRouter.morePath += SettingsRoute.root
            appRouter.morePath += destination.route
            appRouter.selectedTab = AppRouter.TabIdentifier.more
        }
        is HubRow.Destination.Web -> openURL.open(destination.area, configuredServer)
    }
}
