package dev.healthlog.android.repositories

import dev.healthlog.android.models.documents.DocumentAIRun
import dev.healthlog.android.models.documents.DocumentAIRunFailure
import dev.healthlog.android.models.documents.DocumentAIRunStatus
import dev.healthlog.android.services.APIClientProtocol
import dev.healthlog.android.services.APIRequest
import dev.healthlog.android.services.HTTPMethod
import dev.healthlog.android.util.HLError
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeSource
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.serialization.KSerializer

/**
 * Waits for one run on the server. It ends with the run, with a cancellation,
 * or after [waitLimit]. A question that was cut off, because the app was away
 * or the network, ends nothing: the run lives on, and is asked for again.
 */
class AIRunsRepository(private val api: APIClientProtocol, private val sleep: suspend (Duration) -> Unit = { delay(it) }) {
    /** [afterEachPoll] may throw to end the wait, when the consent is gone for one. [onStatus] is for a line that says how it goes. */
    suspend fun <RunResult : Any> wait(
        `for`: String,
        firstDelay: Duration,
        result: KSerializer<RunResult>,
        limit: Duration = waitLimit,
        afterEachPoll: suspend () -> Unit = {},
        onStatus: suspend (DocumentAIRunStatus) -> Unit = {},
    ): RunResult {
        val deadline = TimeSource.Monotonic.markNow() + limit
        var delay = firstDelay
        while (true) {
            sleep(clamped(delay))
            currentCoroutineContext().ensureActive()
            if (deadline.hasPassedNow()) throw timedOut(`for`)
            val run = try {
                api.send(APIRequest(DocumentAIRun.serializer(result), HTTPMethod.get, "/api/ai-runs/$`for`"))
            } catch (error: HLError) {
                if (!isResumable(error)) throw error
                delay = maxOf(transportRetryDelay, delay)
                continue
            }
            afterEachPoll()
            onStatus(run.status)
            when (run.status) {
                DocumentAIRunStatus.succeeded ->
                    return run.result ?: throw HLError.Decoding("ai run $`for` succeeded without a readable result")
                DocumentAIRunStatus.failed -> throw error(`for` = run.failure)
                DocumentAIRunStatus.queued, DocumentAIRunStatus.running, DocumentAIRunStatus.unknown ->
                    delay = (run.retryAfterMs ?: 1000).milliseconds
            }
        }
    }

    companion object {
        /** The server says when to ask again. These only stop a zero and an answer that never ends. */
        val minimumPollDelay: Duration = 100.milliseconds
        val maximumPollDelay: Duration = 10.seconds
        val transportRetryDelay: Duration = 2.seconds

        /** The server gives a run up after fifteen minutes. */
        val waitLimit: Duration = 16.minutes

        internal fun clamped(delay: Duration): Duration = delay.coerceIn(minimumPollDelay, maximumPollDelay)

        /** The question never arrived, or its answer did not. */
        internal fun isResumable(error: Throwable): Boolean = error == HLError.Offline || error in setOf(
            HLError.Network(HLError.Underlying.Timeout), HLError.Network(HLError.Underlying.ConnectionLost),
            HLError.Network(HLError.Underlying.WriteCancelled),
        )

        /** A 429 keeps its code when it is about the budget of the day, which is something else than asking too fast. */
        internal fun error(`for`: DocumentAIRunFailure?): HLError {
            val failure = `for` ?: DocumentAIRunFailure(code = "aiRuns.failed", message = "", status = 500)
            if (failure.status == 429 && !failure.code.endsWith("budgetExceeded")) return HLError.RateLimited(retryAfter = null)
            return HLError.Server(failure.status, failure.code, failure.message)
        }

        internal fun timedOut(runId: String): HLError =
            HLError.Server(504, code = "aiRuns.timedOut", message = "ai run $runId did not end")
    }
}
