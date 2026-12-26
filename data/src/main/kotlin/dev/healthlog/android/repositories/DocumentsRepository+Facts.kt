package dev.healthlog.android.repositories

import dev.healthlog.android.models.documents.DocumentFactConfirmRequest
import dev.healthlog.android.models.documents.DocumentFactConfirmResult
import dev.healthlog.android.models.documents.DocumentFactDecision
import dev.healthlog.android.models.documents.ExtractedFact
import dev.healthlog.android.models.documents.HLJSONValue
import dev.healthlog.android.services.APIRequest
import dev.healthlog.android.services.HTTPMethod
import dev.healthlog.android.util.KnownServerVersion
import dev.healthlog.android.util.UserDefaults

// The review of what was read, and the preview pictures.

/** The first server that files a lab value without a day of its own under the document's day. One before it files it under the day of the confirm. */
const val documentDayMinimumServerVersion = "1.46.2"

/** Whether it does. Unknown means no: the review then sends the day it shows. */
fun DocumentsRepository.Companion.filesUndatedByDocument(defaults: UserDefaults = UserDefaults.standard): Boolean =
    KnownServerVersion.isAtLeast(documentDayMinimumServerVersion, defaults = defaults)

/** [fields] is the whole content of the fact with the corrections in it: the server replaces what it holds, so a field left out would be lost. */
suspend fun DocumentsRepository.editFact(documentId: String, factId: String, fields: Map<String, HLJSONValue>): ExtractedFact =
    api.send(APIRequest.patch<ExtractedFact, _>("/api/documents/inbound/$documentId/facts/$factId", fields))

suspend fun DocumentsRepository.confirmFacts(documentId: String, decisions: List<DocumentFactDecision>): DocumentFactConfirmResult =
    api.send(APIRequest.post<DocumentFactConfirmResult, _>("/api/documents/inbound/$documentId/confirm", DocumentFactConfirmRequest(decisions)))

/** A JPEG of about 320 pixels. Asked once: a row whose picture does not come keeps its symbol. */
suspend fun DocumentsRepository.thumbnail(id: String): ByteArray = api.download(
    APIRequest<ByteArray>(
        method = HTTPMethod.get,
        path = "/api/documents/inbound/$id/thumbnail",
        extraHeaders = mapOf("Accept" to "image/jpeg"),
        maxRetries = 0,
    ),
).first
