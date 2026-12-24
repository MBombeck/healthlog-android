package dev.healthlog.android.repositories

import dev.healthlog.android.models.EmptyPayload
import dev.healthlog.android.models.documents.InboundDocumentDetail
import dev.healthlog.android.services.APIRequest

/**
 * Reads the lab values by rule from the text the server has already. No model,
 * so nobody has to agree. They wait for the same review as those of a model.
 */
suspend fun DocumentsRepository.readLabValues(id: String): InboundDocumentDetail =
    api.send(APIRequest.post<InboundDocumentDetail, _>("/api/documents/inbound/$id/lab-values", EmptyPayload()))
