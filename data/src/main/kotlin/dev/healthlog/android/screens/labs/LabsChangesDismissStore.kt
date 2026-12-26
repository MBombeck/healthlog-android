package dev.healthlog.android.screens.labs

import dev.healthlog.android.util.UserDefaults

/** On this phone, for a server that keeps no closed hints. It names a day of the account, so [dev.healthlog.android.stores.LabsStore] empties it at the sign-out. */
object LabsChangesDismissStore {
    const val dismissedPanelKey = "hl.labs.changesBanner.dismissedPanelDate.v1"

    fun dismissedPanelDate(defaults: UserDefaults = UserDefaults.standard): String? = defaults.string(forKey = dismissedPanelKey)

    fun setDismissedPanelDate(date: String?, defaults: UserDefaults = UserDefaults.standard) =
        if (date != null) defaults.set(date, forKey = dismissedPanelKey) else defaults.removeObject(forKey = dismissedPanelKey)
}
