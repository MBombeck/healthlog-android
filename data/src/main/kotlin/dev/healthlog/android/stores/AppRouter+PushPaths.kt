package dev.healthlog.android.stores

/** A page of the settings from anywhere in the app. The way back goes over the settings. */
fun AppRouter.openSettings(leaf: SettingsRoute) {
    selectedTab = AppRouter.TabIdentifier.more
    morePath.clear()
    morePath += SettingsRoute.root
    morePath += leaf
}

/** From `applyMoreStackRoute`: the record of the person, on the stack where its row stands. */
fun AppRouter.openAboutMe() {
    selectedTab = AppRouter.TabIdentifier.more
    morePath.clear()
    morePath += MoreRoute.aboutMe
}

// omitted: applyMoreStackRoute, applyMoreRowRoute, DeepLinkRoute: no link opens a page of this app yet

/** The page that puts a report or a link for a doctor together, from wherever it was asked for. */
fun AppRouter.openShareWithDoctor() {
    selectedTab = AppRouter.TabIdentifier.more
    morePath.clear()
    morePath += MoreRoute.shareWithDoctor
}
