package dev.healthlog.android.repositories

import dev.healthlog.android.services.APIClientProtocol
import dev.healthlog.android.services.APIRequest
import dev.healthlog.android.util.HandWrittenCodable
import dev.healthlog.android.util.KeyedDecodingContainer
import dev.healthlog.android.util.KeyedEncodingContainer
import dev.healthlog.android.util.tryOrNull
import kotlinx.serialization.Serializable

/** Whether the documents of a managed profile are read by themselves. Only its guardian gets here. */
class RecordSettingsRepository(private val api: APIClientProtocol) {
    @Serializable(with = DocumentSettings.Serializer::class)
    data class DocumentSettings(val autoAiRead: Boolean) {
        internal object Serializer : HandWrittenCodable<DocumentSettings>("DocumentSettings") {
            override fun init(c: KeyedDecodingContainer) =
                DocumentSettings(autoAiRead = tryOrNull { c.decodeIfPresent<Boolean>("autoAiRead") } ?: false)

            override fun encode(value: DocumentSettings, c: KeyedEncodingContainer) = c.encode(value.autoAiRead, "autoAiRead")
        }
    }

    @Serializable
    data class Envelope(val recordId: String? = null, val settings: DocumentSettings)

    suspend fun documentSettings(): DocumentSettings = api.send(APIRequest.get<Envelope>(documentsPath)).settings

    suspend fun setAutoAiRead(isOn: Boolean): DocumentSettings =
        api.send(APIRequest.patch<Envelope, _>(documentsPath, DocumentSettings(autoAiRead = isOn))).settings

    companion object {
        const val documentsPath = "/api/record-settings/documents"
    }
}
