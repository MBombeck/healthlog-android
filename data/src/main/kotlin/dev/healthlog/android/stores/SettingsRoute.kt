package dev.healthlog.android.stores

import dev.healthlog.android.util.RawRepresentable
import dev.healthlog.android.util.fromRawValue

/**
 * A page of the settings on the stack of the More tab. Swift has the rows of
 * the hub and the pages behind them as two kinds of value; one is enough here.
 */
enum class SettingsRoute {
    root,

    // The rows of the hub, Swift: `HubRow`.
    account,
    dashboard,
    integrations,
    mcp,
    apiTokens,
    sources,
    assistant,
    serverSync,
    export,
    healthScore,
    modules,
    advanced,
    about,
    notifications,

    /** Preventive care. */
    checkups,

    /** When each reminder came. Only here, see `ReminderLog`. */
    reminderLog,

    // The pages behind them.
    /** What the insights show. The shell opens it: the page needs those of the insights. */
    insightsCustomization,
    security,
    passkeys,
    twoFactor,
    sessions,
    serverAccessHeaders,
    sourcePriorityEditor,

    /** The tiles of the start page. Swift pushes the page itself. */
    dashboardCustomization,

    /** Health Connect. The shell opens it: only a page of the app can put the questions to the phone. */
    appleHealthDetail,
    importData,
    licenses,
}

/** A service of the account, with a page of its own. */
enum class IntegrationRoute(override val rawValue: String) : RawRepresentable {
    withings("withings"),
    whoop("whoop"),
    oura("oura"),
    polar("polar"),
    fitbit("fitbit"),
    strava("strava"),
    nightscout("nightscout"),
    ;

    companion object {
        /** The name the server uses. Null for a service without a page here, and for Fitbit, which ends and is never offered. */
        fun of(source: String): IntegrationRoute? = entries.fromRawValue(source.takeIf { it != fitbit.rawValue })
    }
}

/** `SettingsRoute.integration(_:)` */
data class SettingsIntegrationRoute(val route: IntegrationRoute)

// inlined: integration: SettingsIntegrationRoute
// omitted: appleHealthImport: the file an iPhone exports is read by the server, in the browser
// omitted: cycle: is WellbeingRoute
