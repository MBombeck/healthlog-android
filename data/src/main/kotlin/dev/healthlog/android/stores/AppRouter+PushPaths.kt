package dev.healthlog.android.stores

import dev.healthlog.android.models.ModuleKey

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

/** The vault, for what another app shared. */
fun AppRouter.openDocuments() {
    selectedTab = AppRouter.TabIdentifier.more
    morePath.clear()
    morePath += MoreRoute.documents
}

/** The list of the laboratory, where the reading of a notice stands. */
fun AppRouter.openLabs() {
    if (isOff(ModuleKey.labs)) return landOnHome(moduleOff = ModuleKey.labs)
    selectedTab = AppRouter.TabIdentifier.more
    morePath.clear()
    morePath += MoreRoute.labs
}
// omitted: applyMoreStackRoute, applyMoreRowRoute, DeepLinkRoute: no link opens a page of this app yet

/** The page that puts a report or a link for a doctor together, from wherever it was asked for. */
fun AppRouter.openShareWithDoctor() {
    selectedTab = AppRouter.TabIdentifier.more
    morePath.clear()
    morePath += MoreRoute.shareWithDoctor
}
