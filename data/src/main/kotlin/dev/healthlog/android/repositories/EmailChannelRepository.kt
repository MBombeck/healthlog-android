package dev.healthlog.android.repositories

import dev.healthlog.android.models.EmailChannelConfig
import dev.healthlog.android.models.EmailChannelSaveBody
import dev.healthlog.android.models.EmptyPayload
import dev.healthlog.android.models.NotificationChannelTestResult
import dev.healthlog.android.services.APIClientProtocol
import dev.healthlog.android.services.APIRequest
import kotlinx.serialization.json.put

/** Notifications by e-mail, on a server whose operator set up the sending. */
class EmailChannelRepository(private val api: APIClientProtocol) {
    suspend fun config(): EmailChannelConfig = api.send(APIRequest.get<EmailChannelConfig>(path))

    suspend fun save(recipient: String, enabled: Boolean) = api.sendVoid(APIRequest.put<EmptyPayload, _>(path, EmailChannelSaveBody(recipient, enabled)))

    suspend fun test(): NotificationChannelTestResult = api.send(
        APIRequest.post<NotificationChannelTestResult, _>(testPath, EmptyBody(), maxRetries = NotificationServicesRepository.channelTestMaxRetries),
    )

    companion object {
        const val path = "/api/settings/email"
        const val testPath = "/api/settings/email/test"
    }
}

// inlined: EmailChannelTestBody: EmptyBody
