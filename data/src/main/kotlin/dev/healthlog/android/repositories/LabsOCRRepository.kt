package dev.healthlog.android.repositories

import dev.healthlog.android.models.documents.DocumentAIConsentError
import dev.healthlog.android.models.documents.DocumentAIRunAccepted
import dev.healthlog.android.models.documents.DocumentAIRunStatus
import dev.healthlog.android.models.labs.LabUploadInterrupted
import dev.healthlog.android.models.labs.LabsOCRCapability
import dev.healthlog.android.models.labs.LabsOCRCommitRequest
import dev.healthlog.android.models.labs.LabsOCRCommitResult
import dev.healthlog.android.models.labs.LabsOCRExtractResult
import dev.healthlog.android.services.APIClientProtocol
import dev.healthlog.android.services.APIRequest
import dev.healthlog.android.services.HTTPMethod
import dev.healthlog.android.services.IdempotencyKey
import dev.healthlog.android.util.HLError
import dev.healthlog.android.util.HTTPURLResponse
import dev.healthlog.android.util.encodeJSON
import dev.healthlog.android.util.tryOrNull
import java.util.Locale
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.time.Duration.Companion.milliseconds
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import kotlinx.serialization.builtins.ByteArraySerializer
import okio.ByteString

/**
 * A lab report read by the server: whether it can, the read, and the rows a
 * person confirmed. A report is a document, so it goes out with the same
 * consent as every other, never twice by itself, and the consent is checked
 * again after every question. An actor in Swift.
 */
class LabsOCRRepository(
    private val api: APIClientProtocol,
    private val consent: DocumentAIConsentLeaseProvider,
    private val runs: AIRunsRepository = AIRunsRepository(api),
    private val uploadGrace: LabUploadGraceProviding = NoLabUploadGrace,
) {
    sealed interface Upload {
        data class Jpeg(val data: ByteString) : Upload
        data class Pdf(val data: ByteString) : Upload

        /** Read on the device. The picture stays here. */
        data class Text(val text: String) : Upload
    }

    /** Null when the server cannot say, for whatever reason. */
    suspend fun capability(): LabsOCRCapability? = tryOrNull { api.send(APIRequest.get<LabsOCRCapability>("/api/labs/ocr/capability")) }

    /** The rows the server proposes. Throws its refusal, or that nobody agreed. */
    suspend fun extract(upload: Upload, onStatus: suspend (DocumentAIRunStatus) -> Unit = {}): LabsOCRExtractResult {
        val request = extractRequest(`for` = upload)
        val lease = consent.currentLease()
        if (lease == null || consent.currentLease() != lease) throw DocumentAIConsentError.ConsentRequired
        val leased = APIRequest(
            response = ByteArraySerializer(),
            method = request.method,
            path = request.path,
            body = request.body,
            extraHeaders = request.extraHeaders + ("Authorization" to lease.authorizationHeader),
            maxRetries = 0,
            allowsAuthenticationRecovery = false,
        )
        val check: suspend () -> Unit = { if (consent.currentLease() != lease) throw DocumentAIConsentError.ConsentRequired }
        val (data, response) = sendUnderGrace(leased)
        check()
        if (response.statusCode != 202) return DocumentsRepository.decodeEnvelope(data, LabsOCRExtractResult.serializer())
        val accepted = DocumentsRepository.decodeEnvelope(data, DocumentAIRunAccepted.serializer())
        return runs.wait(
            `for` = accepted.runId,
            firstDelay = (accepted.pollAfterMs ?: 1000).milliseconds,
            result = LabsOCRExtractResult.serializer(),
            afterEachPoll = check,
            onStatus = onStatus,
        )
    }

    /** Keeps the upload alive for a while when somebody leaves the app right after "read". The waiting afterwards takes itself up again. */
    private suspend fun sendUnderGrace(request: APIRequest<ByteArray>): Pair<ByteArray, HTTPURLResponse> = coroutineScope {
        val expired = LabUploadOnce()
        val transfer = async { api.download(request) }
        val end = uploadGrace.begin(name = "HealthLog.labReportUpload") {
            expired.take()
            transfer.cancel()
        }
        try {
            transfer.await()
        } catch (cancellation: CancellationException) {
            if (currentCoroutineContext().isActive && expired.isTaken) throw LabUploadInterrupted.BackgroundTimeEnded
            throw cancellation
        } finally {
            withContext(NonCancellable) { end() }
        }
    }

    /** The key stays the same while the rows do, so a repetition is answered from the first write. */
    suspend fun commit(body: LabsOCRCommitRequest, idempotencyKey: IdempotencyKey): LabsOCRCommitResult =
        api.send(APIRequest.post<LabsOCRCommitResult, _>("/api/labs/ocr/commit", body, idempotencyKey = idempotencyKey))

    companion object {
        /** The server takes no larger file. */
        const val maxUploadBytes = 12 * 1024 * 1024

        fun tooLarge() = HLError.Server(413, code = "labs.ocr.fileTooLarge", message = "file too large")

        /** Without credentials. */
        fun extractRequest(`for`: Upload): APIRequest<ByteArray> {
            val path = "/api/labs/ocr/extract"
            val prefer = mapOf("Prefer" to "respond-async")
            val (data, isPDF) = when (`for`) {
                is Upload.Text -> return APIRequest<ByteArray>(
                    method = HTTPMethod.post, path = path, body = encodeJSON(mapOf("mode" to "text", "text" to `for`.text)), extraHeaders = prefer,
                )
                is Upload.Jpeg -> `for`.data to false
                is Upload.Pdf -> `for`.data to true
            }
            if (data.size > maxUploadBytes) throw tooLarge()
            val boundary = "HLLabReport-${UUID.randomUUID().toString().uppercase(Locale.ROOT)}"
            val form = MultipartForm(boundary)
            form.file("file", if (isPDF) "report.pdf" else "report.jpg", if (isPDF) "application/pdf" else "image/jpeg", data)
            return APIRequest<ByteArray>(
                method = HTTPMethod.post, path = path, body = form.finish(),
                extraHeaders = prefer + ("Content-Type" to "multipart/form-data; boundary=$boundary"),
            )
        }
    }
}

// MARK: - Upload grace

/** Some time in the background for one upload. `begin` answers how to end it; `onExpiry` runs when the system wants it back earlier. */
interface LabUploadGraceProviding {
    suspend fun begin(name: String, onExpiry: () -> Unit): suspend () -> Unit
}

/** True for the first who takes it. */
internal class LabUploadOnce {
    private val taken = AtomicBoolean()

    fun take(): Boolean = !taken.getAndSet(true)

    val isTaken: Boolean
        get() = taken.get()
}

/** Nobody grants time, as in a test. The app has `WorkManagerLabUploadGrace`. */
object NoLabUploadGrace : LabUploadGraceProviding {
    override suspend fun begin(name: String, onExpiry: () -> Unit): suspend () -> Unit = {}
}

// inlined: UIKitLabUploadGrace: `WorkManagerLabUploadGrace`, a job of the system instead of a background task
// omitted: Box, identifier: parts of that background task
