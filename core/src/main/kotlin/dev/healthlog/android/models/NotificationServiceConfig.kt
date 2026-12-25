package dev.healthlog.android.models

import dev.healthlog.android.util.RawRepresentable
import dev.healthlog.android.util.fromRawValue
import kotlinx.serialization.Serializable

/** `GET /api/settings/ntfy`. The token itself never comes back, only whether there is one. */
@Serializable
data class NtfyConfig(val enabled: Boolean, val serverUrl: String, val topic: String, val hasAuthToken: Boolean = false)

enum class TelegramWebhookState(override val rawValue: String) : RawRepresentable {
    active("active"),

    /** Telegram cannot reach the server, so buttons under a message do nothing. */
    unreachable("unreachable"),
}

/** `GET /api/settings/telegram`. */
@Serializable
data class TelegramConfig(
    val enabled: Boolean,
    val hasBotToken: Boolean,
    val chatId: String? = null,
    /** As the server spells it, so a new word does not cost the card. */
    val webhook: String? = null,
) {
    val webhookState: TelegramWebhookState?
        get() = TelegramWebhookState.entries.fromRawValue(webhook)

    val isSendOnly: Boolean
        get() = webhookState == TelegramWebhookState.unreachable
}

/** `GET /api/settings/webhook`. */
@Serializable
data class WebhookConfig(
    val enabled: Boolean,
    val url: String,
    val headerName: String = "",
    val hasHeaderValue: Boolean = false,
    val format: WebhookFormat = WebhookFormat.generic,
)

/** How the body of the webhook is laid out. */
@Serializable(WebhookFormat.Serializer::class)
enum class WebhookFormat(override val rawValue: String) : RawRepresentable {
    generic("generic"),
    gotify("gotify"),

    /** One this app does not know. It is shown as nothing and never sent back. */
    unknown("unknown"),
    ;

    object Serializer : TolerantServerEnum<WebhookFormat>(entries, unknownFallback = unknown, wireVocabulary = "WebhookFormat")

    companion object {
        val selectable = listOf(generic, gotify)
    }
}

/** Which ways the operator allows at all. */
@Serializable
data class GlobalServicesFlags(val telegramGlobal: Boolean, val ntfyGlobal: Boolean, val webPushGlobal: Boolean) {
    companion object {
        val allEnabled = GlobalServicesFlags(telegramGlobal = true, ntfyGlobal = true, webPushGlobal = true)
    }
}

@Serializable
data class NotificationChannelTestResult(val sent: Boolean)

// omitted: empty: nothing reads the empty configurations, a card begins with its own fields
