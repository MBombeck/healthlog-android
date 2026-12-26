package dev.healthlog.android.stores

import dev.healthlog.android.models.ConnectionProvider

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

    /** What the coach may do and remembers, and its past conversations. */
    coach,
    coachMemory,
    coachConversations,

    /** Swift pushes the page itself. */
    aboutMe,

    /** A blood pressure monitor whose own app writes to Health Connect. */
    vendorMonitor,

    /** The links a doctor can open. */
    shareLinks,
}

/** A service of the account with a page of its own, in the order of the server's list. */
enum class IntegrationRoute {
    withings,
    whoop,
    googleHealth,
    garmin,
    oura,
    polar,
    fitbit,
    strava,
    nightscout,
    dawarich,
    ;

    /** The connection behind the page. Null for WHOOP, which has a page of its own. */
    val provider: ConnectionProvider?
        get() = if (this == whoop) null else ConnectionProvider.valueOf(name)

    /** The key of the server. */
    val source: String
        get() = provider?.rawValue ?: "whoop"

    companion object {
        /** Null for a service without a page here, and for Fitbit, which is gone from the keys of the server. */
        fun of(source: String): IntegrationRoute? = entries.firstOrNull { it != fitbit && it.source == source }
    }
}

/** `SettingsRoute.integration(_:)` */
data class SettingsIntegrationRoute(val route: IntegrationRoute)

// inlined: integration: SettingsIntegrationRoute
// omitted: cycle: is WellbeingRoute
