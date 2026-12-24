package dev.healthlog.android.screens.notifications

import dev.healthlog.android.util.localized

/** What the row of a channel shows for its state. Shape and word carry it, no colour. */
data class ResolvedChannelState(
    val glyph: String,
    val stateLine: String,
    /** The server gave the channel up or pauses it, which one tap can end. Somebody who switched it off knows why. */
    val needsRetryAction: Boolean,
) {
    companion object {
        val activeState: ResolvedChannelState
            get() = ResolvedChannelState(glyph = "checkmark.circle.fill", stateLine = localized("Active"), needsRetryAction = false)
    }
}

/** The server's code for a failure, in words. One nobody knows yet is shown as it is. */
object NotificationFailureReason {
    fun label(`for`: String): String = apnsLabel(`for`) ?: webPushLabel(`for`) ?: telegramLabel(`for`) ?: genericLabel(`for`) ?: `for`

    /** The push of an iPhone of the same account. */
    private fun apnsLabel(`for`: String): String? = when (`for`) {
        "BadDeviceToken" -> localized("Device unknown — reinstall the app or register the token.")
        "Unregistered" -> localized("App uninstalled on the device — renew the push token.")
        "DeviceTokenNotForTopic" -> localized("Bundle ID does not match the APNs topic.")
        "apns_not_configured" -> localized("APNs key missing on the server — check operator configuration.")
        "apns_network_error" -> localized("Network error connecting to Apple Push.")
        "apns_unknown_failure" -> localized("notifications.error.apns.unknown")
        else -> null
    }

    private fun webPushLabel(`for`: String): String? = when (`for`) {
        "web_push_410_gone", "web_push_404_endpoint" -> localized("notifications.error.webpush.expired")
        "ntfy_410_gone" -> localized("ntfy topic deleted — create a new one.")
        else -> null
    }

    private fun telegramLabel(`for`: String): String? = when (`for`) {
        "telegram_chat_not_found" -> localized("Telegram chat not found — reconnect the bot.")
        "telegram_blocked_by_user" -> localized("The bot was blocked in Telegram.")
        else -> null
    }

    private fun genericLabel(`for`: String): String? = when (`for`) {
        "give_up_after_5_failures" -> localized("Five failures in a row — channel disabled.")
        "hard_reject" -> localized("Upstream rejected the channel permanently.")
        "transient_failure" -> localized("Temporary error — the dispatcher will retry.")
        else -> null
    }
}

// omitted: tint, stateLineTint, voiceOverLabel, notifications_channel_state_active: the row draws and reads one line, HLRowStatus
