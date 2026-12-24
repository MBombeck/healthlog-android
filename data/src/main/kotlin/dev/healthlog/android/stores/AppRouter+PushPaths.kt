package dev.healthlog.android.stores

/** A page of the settings from anywhere in the app. The way back goes over the settings. */
fun AppRouter.openSettings(leaf: SettingsRoute) {
    selectedTab = AppRouter.TabIdentifier.more
    morePath.clear()
    morePath += SettingsRoute.root
    morePath += leaf
}

// omitted: applyMoreStackRoute, applyMoreRowRoute, DeepLinkRoute: no link opens a page of this app yet
