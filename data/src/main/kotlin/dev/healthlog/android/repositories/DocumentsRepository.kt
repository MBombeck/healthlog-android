package dev.healthlog.android.repositories

import dev.healthlog.android.models.AIRefusal
import dev.healthlog.android.models.APIRefusalDetail
import dev.healthlog.android.models.EmptyPayload
import dev.healthlog.android.models.ModuleKey
import dev.healthlog.android.models.documents.DocumentAIConsentError
import dev.healthlog.android.models.documents.DocumentBulkAction
import dev.healthlog.android.models.documents.DocumentBulkRequest
import dev.healthlog.android.models.documents.DocumentBulkResponse
import dev.healthlog.android.models.documents.DocumentKind
import dev.healthlog.android.models.documents.DocumentPatch
import dev.healthlog.android.models.documents.DocumentTextExtractRequest
import dev.healthlog.android.models.documents.DocumentUploadDraft
import dev.healthlog.android.models.documents.DocumentUploadDuplicate
import dev.healthlog.android.models.documents.DocumentUploadError
import dev.healthlog.android.models.documents.DocumentUploadOutcome
import dev.healthlog.android.models.documents.DocumentUsage
import dev.healthlog.android.models.documents.InboundDocument
import dev.healthlog.android.models.documents.InboundDocumentDetail
import dev.healthlog.android.models.documents.InboundDocumentList
import dev.healthlog.android.services.APIClientProtocol
import dev.healthlog.android.services.APIRequest
import dev.healthlog.android.services.HTTPMethod
import dev.healthlog.android.services.IdempotencyKey
import dev.healthlog.android.services.LogSanitizer
import dev.healthlog.android.util.HLError
import dev.healthlog.android.util.HTTPURLResponse
import dev.healthlog.android.util.HandWrittenCodable
import dev.healthlog.android.util.KeyedDecodingContainer
import dev.healthlog.android.util.decodeJSON
import dev.healthlog.android.util.encodeJSON
import dev.healthlog.android.util.tryOrNull
import java.util.Locale
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.Serializable
import okio.Buffer
import okio.ByteString

/**
 * The permission for one operation in which the server hands a document to a
 * model: whose account, with which bearer, and what the person agreed to. A
 * request is sent with this bearer and no other, so a change of accounts in
 * between can never send it for somebody else.
 */
data class DocumentAIConsentLease(val ownerUserID: String, val bearerToken: String, val scope: Scope) {
    sealed interface Scope {
        data object ServerManaged : Scope

        /** By the name the server has for it. The list of providers comes with the settings for them. */
        data class ServerProvider(val provider: String) : Scope
    }

    val authorizationHeader: String
        get() = "Bearer $bearerToken"

    override fun toString(): String = "DocumentAIConsentLease($scope)"
}

/** Asked right before a request, and again after every wait. Null is no. */
class DocumentAIConsentLeaseProvider(private val resolve: suspend () -> DocumentAIConsentLease?) {
    suspend fun currentLease(): DocumentAIConsentLease? = resolve()

    companion object {
        val denied = DocumentAIConsentLeaseProvider { null }
    }
}

/** The refusals a page words differently. */
enum class DocumentAIRefusalKind {
    operatorDisabled,

    /** Not for the record of someone else. */
    recordNotPermitted,
    noProvider,

    /** The server could not find out. Later perhaps. */
    unavailable,
}

/**
 * The vault. Nothing here waits in the outbox: whoever changes a document looks
 * at it and wants to know at once whether it worked. A file is far too large
 * for the outbox anyway. An upload that breaks off is repeated by hand, and the
 * server recognises the same bytes. An actor in Swift.
 */
class DocumentsRepository(
    internal val api: APIClientProtocol,
    /** Refuses unless the app hands in who agreed. */
    internal val externalAIConsent: DocumentAIConsentLeaseProvider = DocumentAIConsentLeaseProvider.denied,
) {
    /** Never sent a second time by itself: every attempt has to ask again. */
    internal suspend fun <Response : Any> requestWithExternalAIConsent(
        request: APIRequest<Response>,
    ): Pair<APIRequest<Response>, DocumentAIConsentLease> {
        val capturedLease = externalAIConsent.currentLease() ?: throw DocumentAIConsentError.ConsentRequired
        if (externalAIConsent.currentLease() != capturedLease) throw DocumentAIConsentError.ConsentRequired
        val leasedRequest = APIRequest(
            response = request.response,
            method = request.method,
            path = request.path,
            query = request.query,
            body = request.body,
            extraHeaders = request.extraHeaders + ("Authorization" to capturedLease.authorizationHeader),
            idempotencyKey = request.idempotencyKey,
            maxRetries = 0,
            failFast = request.failFast,
            streaming = request.streaming,
            allowsAuthenticationRecovery = false,
        )
        return leasedRequest to capturedLease
    }

    internal suspend fun validateExternalAIConsent(capturedLease: DocumentAIConsentLease) {
        if (externalAIConsent.currentLease() != capturedLease) throw DocumentAIConsentError.ConsentRequired
    }

    internal suspend fun <Response : Any> sendWithExternalAIConsent(request: APIRequest<Response>): Response {
        val (leasedRequest, lease) = requestWithExternalAIConsent(request)
        return validating(lease) { api.send(leasedRequest) }
    }

    /** After an answer and after an error alike: a consent that is gone by now is the reason that counts. */
    internal suspend fun <T> validating(lease: DocumentAIConsentLease, body: suspend () -> T): T {
        val answer = try {
            body()
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (error: Exception) {
            validateExternalAIConsent(lease)
            throw error
        }
        validateExternalAIConsent(lease)
        return answer
    }

    // MARK: - Reads

    /** The newest by its date first. */
    suspend fun list(filter: DocumentListFilter = DocumentListFilter(), cursor: String? = null, limit: Int = 50): InboundDocumentList {
        val query = buildList {
            addAll(filter.queryItems())
            add("sort" to "documentDate")
            add("order" to "desc")
            add("limit" to "$limit")
            if (!cursor.isNullOrEmpty()) add("cursor" to cursor)
        }
        return api.send(APIRequest.get<InboundDocumentList>("/api/documents/inbound", query = query))
    }

    suspend fun usage(): DocumentUsage = api.send(APIRequest.get<DocumentUsage>("/api/documents/inbound/usage"))

    suspend fun detail(id: String): InboundDocumentDetail = api.send(APIRequest.get<InboundDocumentDetail>("/api/documents/inbound/$id"))

    /** The file itself, with the headers that name its type. */
    suspend fun original(id: String): Pair<ByteArray, HTTPURLResponse> = api.download(
        APIRequest<ByteArray>(
            method = HTTPMethod.get,
            path = "/api/documents/inbound/$id/original",
            extraHeaders = mapOf("Accept" to "application/pdf, image/*, application/octet-stream"),
        ),
    )

    // MARK: - Metadata writes

    suspend fun update(id: String, patch: DocumentPatch): InboundDocumentDetail =
        api.send(APIRequest.patch<InboundDocumentDetail, _>("/api/documents/inbound/$id", patch))

    /** To be had back for 30 days. */
    suspend fun delete(id: String): Boolean = api.send(APIRequest.delete<DiscardResult>("/api/documents/inbound/$id")).discarded

    /** See [isRestoreConflict]. */
    suspend fun restore(id: String): InboundDocumentDetail =
        api.send(APIRequest.post<InboundDocumentDetail, _>("/api/documents/inbound/$id/restore", EmptyPayload()))

    /** One answer per document. More than the server takes at once go in several requests. */
    suspend fun bulk(ids: List<String>, action: DocumentBulkAction, kind: DocumentKind? = null, episodeId: String? = null): DocumentBulkResponse =
        DocumentBulkResponse(
            ids.chunked(DocumentBulkRequest.maxIds).flatMap { chunk ->
                val body = DocumentBulkRequest(ids = chunk, action = action, kind = kind, episodeId = episodeId)
                api.send(APIRequest.post<DocumentBulkResponse, _>("/api/documents/inbound/bulk", body)).results
            },
        )

    // MARK: - Extraction

    /** Without [text] the server reads the file, and the request must have no body: a JSON body means text. */
    suspend fun extract(id: String, text: DocumentTextExtractRequest? = null): InboundDocumentDetail =
        extractPreferringRun(id = id, body = text?.let { encodeJSON(it) })

    // MARK: - Upload

    /**
     * Stores a file and reads nothing. What [usage] shows to be too much never
     * leaves the device. Not repeated by itself; a repetition by hand is safe,
     * the server knows the bytes. [idempotencyKey] stays the same when the
     * upload is taken up again after the app was ended.
     */
    suspend fun upload(
        draft: DocumentUploadDraft,
        usage: DocumentUsage?,
        idempotencyKey: IdempotencyKey = IdempotencyKey(),
    ): DocumentUploadOutcome {
        if (usage != null && usage.maxFileBytes > 0) {
            if (draft.data.size > usage.maxFileBytes) throw DocumentUploadError.FileTooLarge(maxFileBytes = usage.maxFileBytes)
            if (usage.quotaBytes > 0 && draft.data.size > usage.remainingBytes) {
                throw DocumentUploadError.QuotaExceeded(quotaBytes = usage.quotaBytes, usedBytes = usage.usedBytes)
            }
        }
        val boundary = "HLDocBoundary-${UUID.randomUUID().toString().uppercase(Locale.ROOT)}"
        val req = APIRequest<ByteArray>(
            method = HTTPMethod.post,
            path = "/api/documents/inbound",
            body = multipartBody(draft, boundary),
            extraHeaders = mapOf("Content-Type" to "multipart/form-data; boundary=$boundary", "Accept" to "application/json"),
            idempotencyKey = idempotencyKey,
            maxRetries = 0,
        )
        var answered: Int? = null
        try {
            val (data, response) = api.download(req)
            answered = response.statusCode
            val envelope = decodeJSON<UploadEnvelope>(data)
            val document = envelope.data ?: throw DocumentUploadError.Generic("upload: empty document in response", status = answered)
            return DocumentUploadOutcome(document, isDuplicate = envelope.meta?.duplicate == true || response.statusCode == 200)
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (error: DocumentUploadError) {
            throw error
        } catch (refusal: APIRefusalDetail) {
            DocumentUploadDuplicate.existingId(`in` = refusal)?.let { throw DocumentUploadDuplicate(existingId = it) }
            throw mapServerUploadError(status = refusal.status, draft = draft, usage = usage)
        } catch (error: Exception) {
            throw when {
                error is HLError.RateLimited -> DocumentUploadError.RateLimited
                // A proxy has not read the file, so it waits. That it is too large for the proxy is worth saying.
                error is HLError.Server ->
                    mapServerUploadError(status = if (error.fromElsewhere && error.status != 413) 503 else error.status, draft = draft, usage = usage)
                // The store has its own answer to these two.
                isModuleDisabled(error) || error == HLError.Unauthorized -> error
                else -> DocumentUploadError.Generic(LogSanitizer.redact(error.toString()), status = answered)
            }
        }
    }

    // MARK: - Wire helpers

    @Serializable(with = DiscardResult.Serializer::class)
    private data class DiscardResult(val discarded: Boolean) {
        object Serializer : HandWrittenCodable<DiscardResult>("DiscardResult") {
            override fun init(c: KeyedDecodingContainer) =
                DiscardResult(discarded = tryOrNull { c.decodeIfPresent<Boolean>("discarded") } ?: true)
        }
    }

    /** Read here with its `meta`, which says whether the file was there before. */
    @Serializable(with = UploadEnvelope.Serializer::class)
    private data class UploadEnvelope(val data: InboundDocument?, val meta: Meta?) {
        @Serializable
        data class Meta(val duplicate: Boolean? = null)

        object Serializer : HandWrittenCodable<UploadEnvelope>("UploadEnvelope") {
            override fun init(c: KeyedDecodingContainer) = UploadEnvelope(
                data = c.decodeIfPresent<InboundDocument>("data"),
                meta = tryOrNull { c.decodeIfPresent<Meta>("meta") },
            )
        }
    }

    companion object {
        /** The area is switched off, by the person or by the operator. */
        fun isModuleDisabled(error: Throwable): Boolean = when (error) {
            is HLError.ModuleDisabled -> error.module == ModuleKey.inboundDocuments.wireKey
            is HLError.Server -> error.refuses(403) && (error.code == null || error.code == "module.disabled")
            else -> false
        }

        /** The same document is there again, or this one is gone for good. */
        fun isRestoreConflict(error: Throwable): Boolean = (error as? HLError.Server)?.status == 409

        /** Nobody can read documents. The document itself is untouched. */
        fun isProviderUnsupported(error: Throwable): Boolean = error is HLError.Server && error.refuses(422) &&
            (error.code == "documents.inbound.providerUnsupported" || "providerUnsupported" in error.message)

        /** Null for every other error. */
        fun aiRefusalKind(error: Throwable): DocumentAIRefusalKind? = when {
            error is HLError.AiUnavailable -> when (error.refusal.kind) {
                is AIRefusal.Kind.OperatorDisabled -> DocumentAIRefusalKind.operatorDisabled
                is AIRefusal.Kind.RecordNotPermitted -> DocumentAIRefusalKind.recordNotPermitted
                is AIRefusal.Kind.NoProvider -> DocumentAIRefusalKind.noProvider
                is AIRefusal.Kind.ModuleDisabled, is AIRefusal.Kind.ConsentRequired, is AIRefusal.Kind.Unavailable ->
                    DocumentAIRefusalKind.unavailable
            }
            isProviderUnsupported(error) -> DocumentAIRefusalKind.noProvider
            else -> null
        }

        /** 413 means two things; what is known of the quota tells them apart. */
        fun mapServerUploadError(status: Int, draft: DocumentUploadDraft, usage: DocumentUsage?): DocumentUploadError = when (status) {
            413 -> if (usage != null && usage.quotaBytes > 0 && draft.data.size > usage.remainingBytes) {
                DocumentUploadError.QuotaExceeded(quotaBytes = usage.quotaBytes, usedBytes = usage.usedBytes)
            } else {
                DocumentUploadError.FileTooLarge(maxFileBytes = usage?.maxFileBytes ?: draft.data.size.toLong())
            }
            415 -> DocumentUploadError.UnsupportedType
            429 -> DocumentUploadError.RateLimited
            else -> DocumentUploadError.Generic("HTTP $status", status = status)
        }

        fun multipartBody(draft: DocumentUploadDraft, boundary: String): ByteArray = MultipartForm(boundary).apply {
            file("file", draft.filename, draft.mimeType, draft.data)
            draft.title?.ifEmpty { null }?.let { field("title", it) }
            draft.kind?.let { field("kind", it.rawValue) }
            draft.documentDate?.ifEmpty { null }?.let { field("documentDate", it) }
            for (episodeId in draft.episodeIds) field("episodeIds", episodeId)
            if (draft.defersAIRead) field("aiRead", "defer")
        }.finish()
    }
}

/** `multipart/form-data` as RFC 7578 writes it. */
internal class MultipartForm(private val boundary: String) {
    private val body = Buffer()

    fun file(name: String, filename: String, mimeType: String, data: ByteString) {
        body.writeUtf8("--$boundary\r\nContent-Disposition: form-data; name=\"$name\"; filename=\"$filename\"\r\n")
        body.writeUtf8("Content-Type: $mimeType\r\n\r\n").write(data).writeUtf8("\r\n")
    }

    fun field(name: String, value: String) {
        body.writeUtf8("--$boundary\r\nContent-Disposition: form-data; name=\"$name\"\r\n\r\n$value\r\n")
    }

    fun finish(): ByteArray = body.writeUtf8("--$boundary--\r\n").readByteArray()
}

/** What narrows the list. Its order and its pages are not part of it. */
data class DocumentListFilter(
    val q: String? = null,
    val kinds: List<DocumentKind> = emptyList(),
    val episodeId: String? = null,
    val year: Int? = null,
) {
    val isActive: Boolean
        get() = !q.isNullOrEmpty() || kinds.isNotEmpty() || !episodeId.isNullOrEmpty() || year != null

    /** Each kind counts by itself. */
    val activeCount: Int
        get() = listOf(!q.isNullOrEmpty(), !episodeId.isNullOrEmpty(), year != null).count { it } + kinds.size

    /** A kind is repeated for each one that was chosen. */
    fun queryItems(): List<Pair<String, String>> = buildList {
        if (!q.isNullOrEmpty()) add("q" to q)
        for (kind in kinds) add("kind" to kind.rawValue)
        if (!episodeId.isNullOrEmpty()) add("episodeId" to episodeId)
        year?.let { add("year" to "$it") }
    }
}

// omitted: boundaryLine: a line of MultipartForm
