package dev.healthlog.android.repositories

import dev.healthlog.android.models.EmptyPayload
import dev.healthlog.android.models.GlobalServicesFlags
import dev.healthlog.android.models.NotificationChannelTestResult
import dev.healthlog.android.models.NtfyConfig
import dev.healthlog.android.models.TelegramConfig
import dev.healthlog.android.models.WebhookConfig
import dev.healthlog.android.models.WebhookFormat
import dev.healthlog.android.models.labs.selectable
import dev.healthlog.android.services.APIClientProtocol
import dev.healthlog.android.services.APIRequest
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.put

/** ntfy, Telegram and the webhook. A secret that is not named in a write stays as it is stored. */
class NotificationServicesRepository(private val api: APIClientProtocol) {
    @Serializable
    class SaveNtfyBody(val enabled: Boolean, val serverUrl: String, val topic: String, val authToken: String?)

    @Serializable
    class SaveTelegramBody(val enabled: Boolean, val botToken: String?, val chatId: String?)

    @Serializable
    class SaveWebhookBody(val enabled: Boolean, val url: String, val headerName: String?, val headerValue: String?, val format: String?)

    suspend fun ntfyConfig(): NtfyConfig = api.send(APIRequest.get<NtfyConfig>("/api/settings/ntfy"))

    suspend fun saveNtfy(enabled: Boolean, serverUrl: String, topic: String, authToken: String?) =
        api.sendVoid(APIRequest.put<EmptyPayload, _>("/api/settings/ntfy", SaveNtfyBody(enabled, serverUrl, topic, authToken)))

    suspend fun testNtfy(): NotificationChannelTestResult = test("/api/settings/ntfy/test")

    suspend fun telegramConfig(): TelegramConfig = api.send(APIRequest.get<TelegramConfig>("/api/settings/telegram"))

    suspend fun saveTelegram(enabled: Boolean, botToken: String?, chatId: String?) =
        api.sendVoid(APIRequest.put<EmptyPayload, _>("/api/settings/telegram", SaveTelegramBody(enabled, botToken, chatId)))

    suspend fun testTelegram(): NotificationChannelTestResult = test("/api/settings/telegram/test")

    suspend fun webhookConfig(): WebhookConfig = api.send(APIRequest.get<WebhookConfig>("/api/settings/webhook"))

    /** A format this app does not know is left out, which keeps the stored one. */
    suspend fun saveWebhook(enabled: Boolean, url: String, headerName: String?, headerValue: String?, format: WebhookFormat? = null) {
        val body = SaveWebhookBody(enabled, url, headerName, headerValue, format?.takeIf { it in WebhookFormat.selectable }?.rawValue)
        api.sendVoid(APIRequest.put<EmptyPayload, _>("/api/settings/webhook", body))
    }

    suspend fun testWebhook(): NotificationChannelTestResult = test("/api/settings/webhook/test")

    suspend fun globalServices(): GlobalServicesFlags = api.send(APIRequest.get<GlobalServicesFlags>("/api/settings/global-services"))

    private suspend fun test(path: String): NotificationChannelTestResult =
        api.send(APIRequest.post<NotificationChannelTestResult, _>(path, EmptyBody(), maxRetries = channelTestMaxRetries))

    companion object {
        /** Each repetition would be another message and use up the limit of the server. */
        const val channelTestMaxRetries = 0
    }
}
