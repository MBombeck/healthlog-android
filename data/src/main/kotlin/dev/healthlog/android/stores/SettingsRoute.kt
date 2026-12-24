package dev.healthlog.android.stores

/** A page of the settings on the stack of the More tab. */
enum class SettingsRoute {
    root,

    /** Swift: `HubRow.account`, which is a route of its own there. */
    account,

    /** Swift: `HubRow.about`. */
    about,
    notifications,

    /** When each reminder came. Only here, see `ReminderLog`. */
    reminderLog,
}

// omitted: assistant, integrations, appleHealthImport, appleHealthDetail, security, checkups, cycle, serverAccessHeaders, sessions, passkeys, twoFactor, integration, modules: pages that are not in this app yet and open in the browser
// omitted: IntegrationRoute, withings, whoop, oura, polar, fitbit, strava, nightscout: see above
