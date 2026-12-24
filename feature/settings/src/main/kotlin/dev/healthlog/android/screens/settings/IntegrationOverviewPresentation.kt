package dev.healthlog.android.screens.settings

import dev.healthlog.android.designsystem.HLDateFormat
import dev.healthlog.android.designsystem.HLStatusPill
import dev.healthlog.android.designsystem.HLTimeFormat
import dev.healthlog.android.models.IntegrationOverviewItem
import dev.healthlog.android.screens.settings.sub.AppleHealthIntegrationDetailScreen
import dev.healthlog.android.stores.IntegrationRoute
import dev.healthlog.android.stores.SettingsIntegrationRoute
import dev.healthlog.android.stores.SettingsRoute
import dev.healthlog.android.util.Calendar
import dev.healthlog.android.util.HLClock
import dev.healthlog.android.util.UserDefaults
import dev.healthlog.android.util.localized
import java.time.Instant

/** The words, the signs and the ways of the list the server hands out. */
object IntegrationOverviewPresentation {
    /** A brand as it is, a kind of the app by its words, anything newer by the name the server gives it. */
    fun name(key: String, deviceConnectsAppleHealth: Boolean = false): String = when {
        // This phone is the one that sends: then it is the place the values come from, not an app beside this one.
        key == healthConnectAppKey && deviceConnectsAppleHealth -> AppleHealthIntegrationDetailScreen.name
        key in localizedNames -> localized("integration.overview.name.$key")
        else -> brandNames[key] ?: key
    }

    private val brandNames = mapOf(
        "apple-health" to "Apple Health",
        "health-connect-app" to "HealthLog Sync",
        "withings" to "Withings",
        "whoop" to "WHOOP",
        "google-health" to "Google Health",
        "garmin" to "Garmin",
        "oura" to "Oura",
        "polar" to "Polar",
        "strava" to "Strava",
        "nightscout" to "Nightscout",
        "dawarich" to "Dawarich",
        "telegram" to "Telegram",
        "ntfy" to "ntfy",
    )
    private val localizedNames = setOf("health-connect-remote", "document-sources", "web-push", "webhook", "email", "apns")

    fun icon(key: String, deviceConnectsAppleHealth: Boolean = false): String =
        if (key == healthConnectAppKey && deviceConnectsAppleHealth) "heart.fill" else symbols[key] ?: "link"

    private val symbols = mapOf(
        "apple-health" to "heart.fill",
        "health-connect-app" to "link.circle.fill",
        "withings" to "scalemass.fill",
        "whoop" to "bolt.heart.fill",
        "google-health" to "heart.text.square.fill",
        "garmin" to "applewatch",
        "oura" to "moon.fill",
        "polar" to "stopwatch.fill",
        "strava" to "figure.outdoor.cycle",
        "nightscout" to "drop.circle.fill",
        "dawarich" to "location.circle.fill",
        "health-connect-remote" to "icloud.and.arrow.down.fill",
        "document-sources" to "archivebox.fill",
        "telegram" to "paperplane.fill",
        "ntfy" to "bell.fill",
        "web-push" to "bell.badge.fill",
        "webhook" to "arrow.up.forward.app.fill",
        "email" to "envelope.fill",
        "apns" to "iphone",
    )

    fun isKnown(key: String): Boolean = key in symbols

    fun statusWord(status: IntegrationOverviewItem.Status): String = when (status) {
        IntegrationOverviewItem.Status.active -> localized("integration.overview.status.active")
        IntegrationOverviewItem.Status.error -> localized("integration.overview.status.error")
        IntegrationOverviewItem.Status.off -> localized("integration.overview.status.off")
    }

    fun pill(item: IntegrationOverviewItem): HLStatusPill.State? = item.knownStatus?.let { status ->
        val label = statusWord(status)
        when (status) {
            IntegrationOverviewItem.Status.active -> HLStatusPill.State.Connected(label)
            IntegrationOverviewItem.Status.error -> HLStatusPill.State.Error(label)
            IntegrationOverviewItem.Status.off -> HLStatusPill.State.Disconnected(label)
        }
    }

    fun reasonLine(reason: String?): String? = if (reason in reasonCodes) localized("integration.overview.reason.$reason") else null

    val reasonCodes: Set<String> = setOf(
        "data_arriving", "first_sync_pending", "plan_limited", "permission_limited", "provider_errors",
        "sync_stalled", "no_new_data", "unexpected_silence", "reauth_required", "paused_after_errors",
        "not_connected", "paused", "switched_off", "auto_disabled", "sending_paused", "delivery_failing",
    )

    sealed interface Meta {
        data class Reason(val code: String) : Meta
        data class LastAt(val date: Instant) : Meta
        data object Never : Meta
    }

    /** Trouble names its reason, everything else its last sign of life. */
    fun meta(item: IntegrationOverviewItem): Meta {
        val reason = item.reason?.takeIf { it in reasonCodes }
        val lastAt = item.lastAt
        return when {
            item.knownStatus != IntegrationOverviewItem.Status.active && reason != null -> Meta.Reason(reason)
            lastAt != null -> Meta.LastAt(lastAt)
            reason != null -> Meta.Reason(reason)
            else -> Meta.Never
        }
    }

    fun metaLine(item: IntegrationOverviewItem, now: Instant = HLClock.now(), calendar: Calendar = Calendar.current): String = when (val meta = meta(item)) {
        is Meta.Reason -> reasonLine(meta.code).orEmpty()
        is Meta.LastAt -> localized("integration.overview.lastAt %@", `when`(meta.date, now, calendar))
        is Meta.Never -> localized("integration.overview.never")
    }

    fun `when`(date: Instant, now: Instant = HLClock.now(), calendar: Calendar = Calendar.current): String {
        val time = HLTimeFormat.time(date, UserDefaults.standard)
        val day = date.atZone(calendar.timeZone).toLocalDate()
        val today = now.atZone(calendar.timeZone).toLocalDate()
        return when (day) {
            today -> localized("integration.overview.when.today %@", time)
            today.minusDays(1) -> localized("integration.overview.when.yesterday %@", time)
            else -> localized("integration.overview.when.date %@ %@", HLDateFormat.dayMonth(date, relativeTo = now, calendar = calendar), time)
        }
    }

    const val appleHealthKey = "apple-health"

    /** Apple Health is on the iPhone. A list that names it says so instead of leading nowhere. */
    fun isAppleHealthWithoutDevice(item: IntegrationOverviewItem): Boolean = item.key == appleHealthKey

    fun showsDeviceNote(sources: List<IntegrationOverviewItem>): Boolean = sources.any(::isAppleHealthWithoutDevice)

    const val healthConnectAppKey = "health-connect-app"

    internal fun route(item: IntegrationOverviewItem, deviceConnectsAppleHealth: Boolean = false): HubRow.Destination? = when (item.key) {
        "telegram", "ntfy", "webhook", "email", "apns" -> HubRow.notifications.destination
        healthConnectAppKey -> if (deviceConnectsAppleHealth) HubRow.Destination.Page(SettingsRoute.appleHealthDetail) else null
        else -> IntegrationRoute.of(source = item.key)?.let { HubRow.Destination.Page(SettingsIntegrationRoute(it)) }
    }

    /** A push channel is set up by the phone that wants it, so it cannot be added from a list. */
    internal fun addRoute(item: IntegrationOverviewItem, deviceConnectsAppleHealth: Boolean = false): HubRow.Destination? =
        if (item.key == "apns") null else route(item, deviceConnectsAppleHealth)

    fun addLine(item: IntegrationOverviewItem, deviceConnectsAppleHealth: Boolean = false): String = when {
        isAppleHealthWithoutDevice(item) -> localized("integration.overview.appleHealth.deviceCannotConnect")
        // On this phone the name says it all.
        item.key == healthConnectAppKey -> if (deviceConnectsAppleHealth) "" else localized("integration.overview.brings.${item.key}")
        addRoute(item) == null -> localized("integration.dawarich.webOnly")
        item.setupNote == "own_credentials" -> localized("integration.overview.ownCredentials")
        !isKnown(item.key) -> ""
        else -> localized("integration.overview.brings.${item.key}")
    }
}

// omitted: HealthKitAvailabilityPolicy: deviceConnectsAppleHealth is whether this phone can run Health Connect
