package dev.healthlog.android.repositories

import dev.healthlog.android.models.EmptyPayload
import dev.healthlog.android.models.documents.DocumentAiTextRequest
import dev.healthlog.android.models.documents.DocumentIndexResult
import dev.healthlog.android.models.documents.DocumentReindexResult
import dev.healthlog.android.models.documents.DocumentSuggestResponse
import dev.healthlog.android.models.documents.DocumentSuggestion
import dev.healthlog.android.models.documents.DocumentSummary
import dev.healthlog.android.models.documents.DocumentSummaryMode
import dev.healthlog.android.services.APIRequest
import dev.healthlog.android.services.HTTPMethod
import dev.healthlog.android.util.KnownServerVersion
import dev.healthlog.android.util.UserDefaults
import dev.healthlog.android.util.encodeJSON

// What a model can do with a stored document. A suggestion and a summary are
// written nowhere. Without a text the server reads the file, and then the
// request has no body at all: a JSON body, even an empty one, means text.

/** How the document could be filed. The person looks it over and saves. */
suspend fun DocumentsRepository.suggest(
    id: String,
    text: DocumentAiTextRequest? = null,
    preferRun: Boolean = DocumentsRepository.assistPrefersRun(),
): DocumentSuggestion {
    val path = "/api/documents/inbound/$id/suggest"
    val body = text?.let { encodeJSON(it) }
    if (preferRun) {
        val answer = DocumentSuggestResponse.serializer()
        return sendPreferringRun(path = path, body = body, sync = answer, run = answer).either.suggestions
    }
    return sendWithExternalAIConsent(APIRequest<DocumentSuggestResponse>(method = HTTPMethod.post, path = path, body = body)).suggestions
}

/** In plain words, or the text as it stands. No diagnosis. */
suspend fun DocumentsRepository.summary(
    id: String,
    mode: DocumentSummaryMode = DocumentSummaryMode.summary,
    text: DocumentAiTextRequest? = null,
    preferRun: Boolean = DocumentsRepository.assistPrefersRun(),
): DocumentSummary {
    val path = "/api/documents/inbound/$id/summary"
    val query = listOf("mode" to mode.rawValue)
    val body = text?.let { encodeJSON(it) }
    if (preferRun) {
        val answer = DocumentSummary.serializer()
        return sendPreferringRun(path = path, query = query, body = body, sync = answer, run = answer).either
    }
    return sendWithExternalAIConsent(APIRequest<DocumentSummary>(method = HTTPMethod.post, path = path, query = query, body = body))
}

/** The first server where these two can run in the background. */
internal val DocumentsRepository.Companion.assistRunMinimumServerVersion: String
    get() = "1.40.0"

/** A server nobody knows the version of cannot. */
fun DocumentsRepository.Companion.assistPrefersRun(defaults: UserDefaults = UserDefaults.standard): Boolean =
    KnownServerVersion.isAtLeast(assistRunMinimumServerVersion, defaults = defaults)

/** Makes the text of one document searchable. Once more puts the new text in the place of the old. */
suspend fun DocumentsRepository.index(id: String, text: DocumentAiTextRequest? = null): DocumentIndexResult =
    indexPreferringRun(id = id, body = text?.let { encodeJSON(it) })

/** Every document that is not searchable yet. The server goes on by itself. */
suspend fun DocumentsRepository.reindexAll(): DocumentReindexResult =
    sendWithExternalAIConsent(APIRequest.post<DocumentReindexResult, _>("/api/documents/inbound/reindex", EmptyPayload()))
