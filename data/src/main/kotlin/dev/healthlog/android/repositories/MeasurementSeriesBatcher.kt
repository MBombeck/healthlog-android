package dev.healthlog.android.repositories

import dev.healthlog.android.models.MeasurementSeries
import dev.healthlog.android.models.ServerFeatureKey
import dev.healthlog.android.models.ServerFeatureKeys
import dev.healthlog.android.services.APIClientProtocol
import dev.healthlog.android.services.APIRequest
import dev.healthlog.android.util.HLError
import dev.healthlog.android.util.HandWrittenCodable
import dev.healthlog.android.util.KeyedDecodingContainer
import dev.healthlog.android.util.tryOrNull
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement

/** Several series of one window in one request, for a server that offers it. An actor in Swift. */
class MeasurementSeriesBatcher(
    private val api: APIClientProtocol,
    private val batchingOffered: () -> Boolean = { ServerFeatureKeys.isOpen(ServerFeatureKey.seriesKinds) },
    private val wait: suspend (Duration) -> Unit = { delay(it) },
    dispatcher: CoroutineDispatcher = Dispatchers.Default,
) {
    private class Waiter(val wireKind: String, val answer: CompletableDeferred<MeasurementSeries>)

    /** An entry that cannot be read leaves a gap in its place and costs only its own kind. */
    @Serializable(with = EnvelopeSerializer::class)
    internal class Envelope(val series: List<MeasurementSeries?>)

    internal object EnvelopeSerializer : HandWrittenCodable<Envelope>("MeasurementSeriesBatcher.Envelope") {
        override fun init(c: KeyedDecodingContainer) = Envelope(
            series = c.decode<List<JsonElement>>("series")
                .map { entry -> tryOrNull { c.json.decodeFromJsonElement(MeasurementSeries.serializer(), entry) } },
        )
    }

    private val isolation = dispatcher.limitedParallelism(1)
    private val tasks = CoroutineScope(SupervisorJob() + isolation)
    private val waiting = mutableMapOf<Int, MutableList<Waiter>>()

    /** [wireKind] is the name the route uses. */
    suspend fun series(wireKind: String, days: Int): MeasurementSeries {
        if (!batchingOffered()) return single(wireKind, days)
        val waiter = Waiter(wireKind, CompletableDeferred())
        withContext(isolation) { enqueue(waiter, days) }
        return waiter.answer.await()
    }

    private fun enqueue(waiter: Waiter, days: Int) {
        val batch = waiting.getOrPut(days) { mutableListOf() }
        val opensBatch = batch.isEmpty()
        batch += waiter
        if (distinctKinds(batch).size >= maxKinds) {
            waiting.remove(days)
            tasks.launch { send(batch, days) }
        } else if (opensBatch) {
            tasks.launch {
                wait(window)
                flush(days)
            }
        }
    }

    private suspend fun flush(days: Int) {
        val batch = waiting.remove(days)
        if (!batch.isNullOrEmpty()) send(batch, days)
    }

    /** What the one request leaves open is asked kind by kind, so a failure reaches only those who asked for that kind. */
    private suspend fun send(batch: List<Waiter>, days: Int) {
        val kinds = distinctKinds(batch)
        val answers = mutableMapOf<String, Result<MeasurementSeries>>()
        if (kinds.size > 1) {
            try {
                pair(kinds, with = many(kinds, days)).forEach { (kind, series) -> answers[kind] = Result.success(series) }
            } catch (error: Exception) {
                if (!singlesMayAnswer(after = error)) {
                    batch.forEach { it.answer.completeExceptionally(error) }
                    return
                }
            }
        }
        coroutineScope {
            kinds.filter { it !in answers }.map { kind ->
                async {
                    kind to try {
                        Result.success(single(kind, days))
                    } catch (error: Exception) {
                        Result.failure(error)
                    }
                }
            }.awaitAll()
        }.forEach { (kind, answer) -> answers[kind] = answer }
        for (waiter in batch) {
            val answer = answers[waiter.wireKind] ?: Result.failure(HLError.Unknown("series batch left out ${waiter.wireKind}"))
            answer.fold(onSuccess = { waiter.answer.complete(it) }, onFailure = { waiter.answer.completeExceptionally(it) })
        }
    }

    private suspend fun single(wireKind: String, days: Int): MeasurementSeries =
        api.send(APIRequest.get<MeasurementSeries>(path, query = listOf("kind" to wireKind, "days" to "$days")))

    private suspend fun many(kinds: List<String>, days: Int): List<MeasurementSeries?> =
        api.send(APIRequest.get<Envelope>(path, query = listOf("kinds" to kinds.joinToString(","), "days" to "$days"))).series

    companion object {
        internal const val maxKinds = 8

        /** How long a request waits for others. */
        internal val window: Duration = 20.milliseconds
        internal const val path = "/api/measurements/series"

        /** Not when nothing reaches the server or the session is the problem: eight more would fail the same way. */
        internal fun singlesMayAnswer(after: Throwable): Boolean = when (after) {
            is CancellationException -> false
            is HLError.Offline, is HLError.Network, is HLError.Canceled, is HLError.Unauthorized, is HLError.RateLimited,
            is HLError.ServerNotConfigured,
            -> false
            else -> true
        }

        private fun distinctKinds(batch: List<Waiter>): List<String> = batch.map { it.wireKind }.distinct()

        /** By their place, as the contract says, and not by the name in the entry. */
        internal fun pair(kinds: List<String>, with: List<MeasurementSeries?>): Map<String, MeasurementSeries> {
            if (kinds.size != with.size) throw HLError.Unknown("series batch answered ${with.size} of ${kinds.size} kinds")
            return kinds.zip(with).mapNotNull { (kind, entry) -> entry?.let { kind to it } }.toMap()
        }
    }
}

// omitted: continuation: a CompletableDeferred
