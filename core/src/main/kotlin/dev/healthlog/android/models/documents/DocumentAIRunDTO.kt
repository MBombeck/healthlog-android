package dev.healthlog.android.models.documents

import dev.healthlog.android.util.HLError
import dev.healthlog.android.util.HandWrittenCodable
import dev.healthlog.android.util.KeyedDecodingContainer
import dev.healthlog.android.util.RawRepresentable
import dev.healthlog.android.util.fromRawValue
import dev.healthlog.android.util.tryOrNull
import kotlinx.serialization.DeserializationStrategy
import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable

// A read that runs in the background: the server answers 202 with an id, and
// the run is asked for until it ended. An older server answers 200 with the
// result at once.

@Serializable(with = DocumentAIRunAccepted.Serializer::class)
data class DocumentAIRunAccepted(
    val runId: String,
    /** Milliseconds to wait before the first question. */
    val pollAfterMs: Int?,
) {
    internal object Serializer : HandWrittenCodable<DocumentAIRunAccepted>("DocumentAIRunAccepted") {
        override fun init(c: KeyedDecodingContainer) =
            DocumentAIRunAccepted(runId = c.decode<String>("runId"), pollAfterMs = tryOrNull { c.decodeIfPresent<Int>("pollAfterMs") })
    }
}

enum class DocumentAIRunStatus(override val rawValue: String) : RawRepresentable {
    queued("QUEUED"),
    running("RUNNING"),
    succeeded("SUCCEEDED"),
    failed("FAILED"),

    /** Asked for again, like one that runs. */
    unknown("unknown"),
}

@Serializable(with = DocumentAIRunFailure.Serializer::class)
data class DocumentAIRunFailure(val code: String, val message: String, val status: Int) {
    /** The error the route would have answered with, so everyone reads a failed run like a failed request. */
    val asError: HLError
        get() = if (status == 429) HLError.RateLimited(retryAfter = null) else HLError.Server(status, code, message)

    internal object Serializer : HandWrittenCodable<DocumentAIRunFailure>("DocumentAIRunFailure") {
        override fun init(c: KeyedDecodingContainer) = DocumentAIRunFailure(
            code = tryOrNull { c.decodeIfPresent<String>("code") } ?: "aiRuns.failed",
            message = tryOrNull { c.decodeIfPresent<String>("message") } ?: "",
            status = tryOrNull { c.decodeIfPresent<Int>("status") } ?: 500,
        )
    }
}

/** `GET /api/ai-runs/{id}`. [result] also is null when it could not be read. */
data class DocumentAIRun<Result : Any>(
    val id: String,
    val status: DocumentAIRunStatus,
    val result: Result?,
    val failure: DocumentAIRunFailure?,
    val retryAfterMs: Int?,
) {
    class Serializer<Result : Any>(private val payload: DeserializationStrategy<Result>) : HandWrittenCodable<DocumentAIRun<Result>>("DocumentAIRun") {
        override fun init(c: KeyedDecodingContainer) = DocumentAIRun(
            id = tryOrNull { c.decodeIfPresent<String>("id") } ?: "",
            status = tryOrNull { c.decodeIfPresent<String>("status") }?.let { DocumentAIRunStatus.entries.fromRawValue(it) }
                ?: DocumentAIRunStatus.unknown,
            result = tryOrNull { c.decodeIfPresent("result", payload) },
            failure = tryOrNull { c.decodeIfPresent<DocumentAIRunFailure>("error") },
            retryAfterMs = tryOrNull { c.decodeIfPresent<Int>("retryAfterMs") },
        )
    }

    companion object {
        fun <Result : Any> serializer(payload: KSerializer<Result>): KSerializer<DocumentAIRun<Result>> = Serializer(payload)
    }
}

/** What a run that read facts says about itself. The facts are read from the document. */
@Serializable(with = DocumentExtractRunResult.Serializer::class)
data class DocumentExtractRunResult(val documentId: String, val factsStaged: Int, val incomplete: Boolean) {
    internal object Serializer : HandWrittenCodable<DocumentExtractRunResult>("DocumentExtractRunResult") {
        override fun init(c: KeyedDecodingContainer) = DocumentExtractRunResult(
            documentId = tryOrNull { c.decodeIfPresent<String>("documentId") } ?: "",
            factsStaged = c.flexInt("factsStaged")?.toInt() ?: 0,
            incomplete = tryOrNull { c.decodeIfPresent<Boolean>("incomplete") } ?: false,
        )
    }
}
