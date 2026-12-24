package dev.healthlog.android.repositories

import dev.healthlog.android.models.APIEnvelope
import dev.healthlog.android.models.documents.DocumentAIRun
import dev.healthlog.android.models.documents.DocumentAIRunAccepted
import dev.healthlog.android.models.documents.DocumentAIRunFailure
import dev.healthlog.android.models.documents.DocumentAIRunStatus
import dev.healthlog.android.models.documents.DocumentExtractRunResult
import dev.healthlog.android.models.documents.DocumentIndexResult
import dev.healthlog.android.models.documents.InboundDocumentDetail
import dev.healthlog.android.services.APIRequest
import dev.healthlog.android.services.HTTPMethod
import dev.healthlog.android.util.HLError
import dev.healthlog.android.util.hlJson
import dev.healthlog.android.util.tryOrNull
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeSource
import kotlinx.coroutines.delay
import kotlinx.serialization.KSerializer
import kotlinx.serialization.builtins.ByteArraySerializer

// Reads that may take a while. The app always asks for one in the background: a
// server that can do it answers 202 with a run, which is asked for until it
// ends; an older one answers 200 with the result. The consent is checked again
// after every question, so signing out ends the wait.

internal val DocumentsRepository.Companion.respondAsyncHeaders: Map<String, String>
    get() = mapOf("Prefer" to "respond-async")

/** The server says when to ask again. These only stop a zero and an answer that never ends. */
internal val DocumentsRepository.Companion.minimumPollDelay: Duration
    get() = 100.milliseconds
internal val DocumentsRepository.Companion.maximumPollDelay: Duration
    get() = 10.seconds

/** The server ends a run long before. */
internal val DocumentsRepository.Companion.runWaitLimit: Duration
    get() = 20.minutes

/** At once, or by a run. */
internal sealed interface ReadOutcome<out Sync, out RunResult> {
    data class Synchronous<out Sync>(val value: Sync) : ReadOutcome<Sync, Nothing>
    data class Run<out RunResult>(val value: RunResult) : ReadOutcome<Nothing, RunResult>
}

/** Busy: nothing was read and nothing counted. */
fun DocumentsRepository.Companion.isReaderBusy(error: Throwable): Boolean = serverCode(of = error) == "aiRuns.readerBusy"

/** The reader stopped before a single value was complete. */
fun DocumentsRepository.Companion.isOutputLimit(error: Throwable): Boolean = serverCode(of = error) == "documents.inbound.outputLimit"

private fun serverCode(of: Throwable): String? = (of as? HLError.Server)?.code

/** [body] is null when the server reads the file itself. */
internal suspend fun <Sync : Any, RunResult : Any> DocumentsRepository.sendPreferringRun(
    path: String,
    query: List<Pair<String, String>> = emptyList(),
    body: ByteArray?,
    sync: KSerializer<Sync>,
    run: KSerializer<RunResult>,
): ReadOutcome<Sync, RunResult> {
    val trigger = APIRequest(
        response = ByteArraySerializer(), method = HTTPMethod.post, path = path, query = query, body = body,
        extraHeaders = DocumentsRepository.respondAsyncHeaders,
    )
    val (leasedRequest, lease) = requestWithExternalAIConsent(trigger)
    return validating(lease) {
        val (data, response) = api.download(leasedRequest)
        validateExternalAIConsent(lease)
        if (response.statusCode == 202) {
            val accepted = DocumentsRepository.decodeEnvelope(data, DocumentAIRunAccepted.serializer())
            ReadOutcome.Run(waitForRun(accepted.runId, firstDelay = (accepted.pollAfterMs ?: 1000).milliseconds, lease = lease, result = run))
        } else {
            ReadOutcome.Synchronous(DocumentsRepository.decodeEnvelope(data, sync))
        }
    }
}

internal suspend fun <RunResult : Any> DocumentsRepository.waitForRun(
    runId: String,
    firstDelay: Duration,
    lease: DocumentAIConsentLease,
    result: KSerializer<RunResult>,
): RunResult {
    val deadline = TimeSource.Monotonic.markNow() + DocumentsRepository.runWaitLimit
    var delay = firstDelay
    while (true) {
        delay(DocumentsRepository.clampedPollDelay(delay))
        val run = api.send(APIRequest(DocumentAIRun.serializer(result), HTTPMethod.get, "/api/ai-runs/$runId"))
        validateExternalAIConsent(lease)
        when (run.status) {
            DocumentAIRunStatus.succeeded ->
                return run.result ?: throw HLError.Decoding("ai run $runId succeeded without a readable result")
            DocumentAIRunStatus.failed -> throw (run.failure ?: DocumentAIRunFailure(code = "aiRuns.failed", message = "", status = 500)).asError
            DocumentAIRunStatus.queued, DocumentAIRunStatus.running, DocumentAIRunStatus.unknown -> delay = (run.retryAfterMs ?: 1000).milliseconds
        }
        if (deadline.hasPassedNow()) throw HLError.Server(504, code = "aiRuns.timedOut", message = "ai run $runId did not end")
    }
}

internal fun DocumentsRepository.Companion.clampedPollDelay(delay: Duration): Duration = delay.coerceIn(minimumPollDelay, maximumPollDelay)

/** What `send` does with an answer, for one that was fetched as bytes. */
internal fun <T : Any> DocumentsRepository.Companion.decodeEnvelope(data: ByteArray, payload: KSerializer<T>): T {
    val text = data.decodeToString()
    tryOrNull { hlJson.decodeFromString(APIEnvelope.Serializer(payload), text) }?.data?.let { return it }
    return hlJson.decodeFromString(payload, text)
}

/** A run answers with a summary, so the document is read afterwards. */
internal suspend fun DocumentsRepository.extractPreferringRun(id: String, body: ByteArray?): InboundDocumentDetail {
    val outcome = sendPreferringRun(
        path = "/api/documents/inbound/$id/extract", body = body,
        sync = InboundDocumentDetail.serializer(), run = DocumentExtractRunResult.serializer(),
    )
    return when (outcome) {
        is ReadOutcome.Synchronous -> outcome.value
        is ReadOutcome.Run -> {
            val refreshed = detail(id)
            if (outcome.value.incomplete) refreshed.copy(extractionIncomplete = true) else refreshed
        }
    }
}

internal suspend fun DocumentsRepository.indexPreferringRun(id: String, body: ByteArray?): DocumentIndexResult =
    sendPreferringRun(
        path = "/api/documents/inbound/$id/index", body = body,
        sync = DocumentIndexResult.serializer(), run = DocumentIndexResult.serializer(),
    ).either

/** Where both ways answer with the same. */
internal val <T> ReadOutcome<T, T>.either: T
    get() = when (this) {
        is ReadOutcome.Synchronous -> value
        is ReadOutcome.Run -> value
    }
