package dev.healthlog.android.services

import dev.healthlog.android.util.HTTPURLResponse
import dev.healthlog.android.util.absoluteString
import dev.healthlog.android.util.sha256Hex
import kotlin.coroutines.EmptyCoroutineContext
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeMark
import kotlin.time.TimeSource
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.async
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.withContext

internal typealias Answer = Pair<ByteArray, HTTPURLResponse>

/** One `GET /api/auth/me` for everyone who reads it at once. Touched by the client's own lane only. */
class AuthMeSnapshot {
    internal var ttl: Duration = defaultTTL
    internal var now: () -> TimeMark = { TimeSource.Monotonic.markNow() }
    internal var generation = 0L
        private set
    private var stored: Entry? = null
    private var inFlight: Flight? = null

    private class Entry(val key: String, val storedAt: TimeMark, val answer: Answer)
    private class Flight(val key: String, val generation: Long, val task: Deferred<Answer>)

    internal val isEnabled: Boolean
        get() = ttl > Duration.ZERO

    internal fun cached(key: String): Answer? = stored?.takeIf { it.key == key && it.storedAt.elapsedNow() < ttl }?.answer

    internal fun flight(key: String): Deferred<Answer>? = inFlight?.takeIf { it.key == key && it.generation == generation }?.task

    internal fun begin(key: String, task: Deferred<Answer>) {
        inFlight = Flight(key, generation, task)
    }

    /** An answer that a write overtook is not kept. */
    internal fun finish(key: String, startedIn: Long, result: Answer?) {
        if (inFlight?.key == key && inFlight?.generation == startedIn) inFlight = null
        if (startedIn != generation || result == null || result.second.statusCode !in 200..299) return
        stored = Entry(key, now(), result)
    }

    internal fun invalidate() {
        generation += 1
        stored = null
        inFlight = null
    }

    companion object {
        internal const val path = "/api/auth/me"
        internal val defaultTTL = 10.seconds
    }
}

/** One request for identical reads that are on the wire at the same moment. */
class SharedReadFlights {
    internal var generation = 0L
        private set
    private val flights = mutableMapOf<String, Pair<Long, Deferred<Answer>>>()

    /** Every read on the wire, also after a write emptied [flights]. */
    private val running = mutableSetOf<Deferred<Answer>>()
    private val landed = mutableMapOf<String, Pair<TimeMark, Answer>>()

    internal fun recent(key: String): Answer? = landed[key]?.takeIf { it.first.elapsedNow() < holdFor }?.second

    internal fun flight(key: String): Deferred<Answer>? = flights[key]?.takeIf { it.first == generation }?.second

    internal fun begin(key: String, task: Deferred<Answer>) {
        flights[key] = generation to task
        running += task
    }

    internal fun finish(key: String, task: Deferred<Answer>, startedIn: Long, answer: Answer?) {
        running -= task
        if (flights[key]?.first == startedIn) flights.remove(key)
        if (startedIn != generation || answer == null || answer.second.statusCode !in 200..299) return
        landed[key] = TimeSource.Monotonic.markNow() to answer
    }

    internal fun invalidate() {
        generation += 1
        flights.clear()
        landed.clear()
    }

    /** At the end of the account: the reads themselves end too, those a write already took out of the registry included. */
    internal fun cancelAll() {
        running.toList().forEach { it.cancel() }
        running.clear()
        invalidate()
    }

    companion object {
        internal val routes: List<Pair<String, Map<String, String>>> = listOf(
            "/api/analytics" to mapOf("slice" to "summaries"),
            // The marks of a chart: the same whole record for every page, asked by the page on screen and by each neighbour.
            "/api/insights/context" to emptyMap(),
        )

        /** For the two readers of one page. Not a cache. */
        internal val holdFor = 3.seconds
    }
}

/** Uploads of a sync never change what `/api/auth/me` answers. Every other write may. */
internal val APIClient.Companion.writesLeavingAuthMe: List<String>
    get() = listOf("/api/measurements", "/api/workouts", "/api/mood-entries")

internal fun APIClient.Companion.writeLeavesAuthMe(path: String): Boolean =
    writesLeavingAuthMe.any { path == it || path.startsWith("$it/") }

/** The way every request takes: joins an equal read that is on its way, and forgets both around a write. */
internal suspend fun APIClient.executeSharingAuthMe(request: APIRequest<*>): Answer {
    if (request.method != HTTPMethod.get) {
        sharedReadFlights.invalidate()
        try {
            if (APIClient.writeLeavesAuthMe(request.path)) return execute(request)
            authMeSnapshot.invalidate()
            try {
                return execute(request)
            } finally {
                authMeSnapshot.invalidate()
            }
        } finally {
            sharedReadFlights.invalidate()
        }
    }
    if (APIClient.sharesInFlightRead(request)) return executeJoiningFlight(request)
    if (!authMeSnapshot.isEnabled || !APIClient.sharesAuthMeSnapshot(request)) return execute(request)
    val key = authMeSnapshotKey(request)
    authMeSnapshot.cached(key)?.let { return it }
    authMeSnapshot.flight(key)?.let { return it.joined() }
    val generation = authMeSnapshot.generation
    val task = ownTask(request)
    authMeSnapshot.begin(key, task)
    return try {
        task.joined().also { authMeSnapshot.finish(key, startedIn = generation, result = it) }
    } catch (error: Exception) {
        authMeSnapshot.finish(key, startedIn = generation, result = null)
        throw error
    }
}

private suspend fun APIClient.executeJoiningFlight(request: APIRequest<*>): Answer {
    val key = authMeSnapshotKey(request)
    sharedReadFlights.recent(key)?.let { return it }
    sharedReadFlights.flight(key)?.let { return it.joined() }
    val generation = sharedReadFlights.generation
    val task = ownTask(request)
    sharedReadFlights.begin(key, task)
    return try {
        task.joined().also { sharedReadFlights.finish(key, task, startedIn = generation, answer = it) }
    } catch (error: Exception) {
        sharedReadFlights.finish(key, task, startedIn = generation, answer = null)
        throw error
    }
}

/** The request belongs to everyone who joins it, so the first one leaving must not end it. */
private suspend fun APIClient.ownTask(request: APIRequest<*>): Deferred<Answer> {
    val owner = currentCoroutineContext()[RequestOwnerBinding] ?: EmptyCoroutineContext
    return tasks.async(owner) { execute(request) }
}

private suspend fun Deferred<Answer>.joined(): Answer = withContext(NonCancellable) { await() }

internal fun APIClient.Companion.sharesInFlightRead(request: APIRequest<*>): Boolean {
    if (request.method != HTTPMethod.get || request.body != null || request.extraHeaders.isNotEmpty() || request.failFast ||
        request.streaming || !request.allowsAuthenticationRecovery
    ) {
        return false
    }
    val query = request.query.toMap()
    if (query.size != request.query.size) return false
    return SharedReadFlights.routes.any { it.first == request.path && it.second == query }
}

internal fun APIClient.invalidateAuthMeSnapshot() {
    authMeSnapshot.invalidate()
    sharedReadFlights.invalidate()
}

/** For tests. A lifetime of zero turns the snapshot off. */
internal suspend fun APIClient.configureAuthMeSnapshot(ttl: Duration, now: () -> TimeMark = { TimeSource.Monotonic.markNow() }) =
    withContext(isolation) {
        authMeSnapshot.invalidate()
        authMeSnapshot.ttl = ttl
        authMeSnapshot.now = now
    }

internal fun APIClient.Companion.sharesAuthMeSnapshot(request: APIRequest<*>): Boolean =
    request.method == HTTPMethod.get && request.path == AuthMeSnapshot.path && request.query.isEmpty() && request.body == null &&
        request.extraHeaders.isEmpty() && !request.failFast && !request.streaming && request.allowsAuthenticationRecovery

/** The hash of the address and every header. The bearer itself is not kept. */
private suspend fun APIClient.authMeSnapshotKey(request: APIRequest<*>): String {
    val built = buildURLRequest(request)
    val headers = built.allHTTPHeaderFields.entries.sortedBy { it.key.lowercase() }.joinToString("") { "\n${it.key.lowercase()}:${it.value}" }
    return sha256Hex(built.url.absoluteString + headers)
}

// omitted: data, response: the Pair `Answer`
// inlined: cancelSharedReads: APIClient, which overrides it
