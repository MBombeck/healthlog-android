package dev.healthlog.android.cache

import dev.healthlog.android.services.HLLog
import dev.healthlog.android.services.ReachabilityProviding
import dev.healthlog.android.util.DataChangeEpoch
import dev.healthlog.android.util.HLClock
import dev.healthlog.android.util.HLError
import dev.healthlog.android.util.encodeJSON
import dev.healthlog.android.util.hlJson
import dev.healthlog.android.util.timeIntervalSince
import dev.healthlog.android.util.tryOrNull
import dev.healthlog.android.util.value
import java.time.Instant
import java.util.UUID
import kotlin.coroutines.AbstractCoroutineContextElement
import kotlin.coroutines.CoroutineContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.withContext
import kotlinx.serialization.KSerializer
import kotlinx.serialization.serializer

/** What a page hears: first what is stored, then what the server says. */
sealed interface SWRState<out T> {
    data object Empty : SWRState<Nothing>

    /** [age] in seconds. */
    data class Cached<out T>(val value: T, val age: Double) : SWRState<T>
    data class Fresh<out T>(val value: T) : SWRState<T>
    data class Failed<out T>(val error: HLError, val lastKnown: T?) : SWRState<T>
}

/** Who asks. A person who pulls the page down does not wait forever for a request somebody else started. */
enum class RefreshIntent { system, userInitiated }

/** Stored answers first, one request per key at a time, and nothing of one account in the next. An actor in Swift. */
class SWRCoordinator(
    /** Opens the store. Asked once, by the first read. */
    openCache: suspend () -> SWRCache,
    private val reachability: ReachabilityProviding,
    /** Throws the file away and opens a new one. */
    private val rebuildCache: suspend () -> SWRCache = openCache,
    dispatcher: CoroutineDispatcher = Dispatchers.Default,
) {
    constructor(cache: SWRCache, reachability: ReachabilityProviding, dispatcher: CoroutineDispatcher = Dispatchers.Default) :
        this(openCache = { cache }, reachability = reachability, dispatcher = dispatcher)

    internal val isolation = dispatcher.limitedParallelism(1)
    internal val tasks = CoroutineScope(SupervisorJob() + isolation)
    private var cacheState: Deferred<SWRCache> = tasks.async(start = kotlinx.coroutines.CoroutineStart.LAZY) { openCache() }

    /** The request on its way, by key. */
    private val inflight = mutableMapOf<String, Deferred<Any>>()
    private val inflightCount = MutableStateFlow(0)

    /** Counts the ends of sessions. What was fetched under an earlier one is neither written nor handed on. */
    @Volatile
    internal var sessionEpoch = 0
        private set

    internal val pendingWrites = mutableMapOf<UUID, Job>()
    internal val pendingWriteHashes = mutableMapOf<UUID, String>()

    /** For tests: runs between the check and the write of a row. */
    internal var persistGate: (suspend () -> Unit)? = null

    /** Counts the writes of a key. What was fetched before one is older than the shelf. */
    internal val writeGenerations = mutableMapOf<String, Int>()

    /** Fetched, handed on, but not written yet. */
    internal val landed = mutableMapOf<String, LandedValue>()

    /** When a fetch of a key last brought something. Only the moment, never the value. */
    internal val fetchedAt = mutableMapOf<String, Instant>()

    /** The keys somebody in this process has the value of. */
    private val handedOut = mutableSetOf<String>()

    /**
     * Those of them that were changed since. The pages know better than their
     * row, which would bring back a deleted entry. It is for the next process.
     */
    internal val outdatedHere = mutableSetOf<String>()

    /** When the request behind the last value of a key left, see [askedAt]. Only the moment; the first answer of the next account replaces it. */
    internal val requestedAt = mutableMapOf<String, Instant>()

    /** The row a caller saw before it asked, and since when it stands there; null when there was none. */
    private class Seen(val updatedAt: Instant?)

    /** The keys this very call is already fetching. To wait for one of them would be to wait for oneself. */
    private class KeysOnStack(val keys: Set<String>) : AbstractCoroutineContextElement(Key) {
        companion object Key : CoroutineContext.Key<KeysOnStack>
    }

    internal suspend fun cache(): SWRCache = cacheState.value()

    internal suspend fun isOnline(): Boolean = reachability.isCurrentlyOnline()

    internal suspend fun write(key: CacheKey, payload: ByteArray) = cache().write(key, payload)

    /** Seconds. */
    suspend fun sweepOlderThan(maxAge: Double, now: Instant = HLClock.now()): Int = withContext(isolation) {
        tryOrNull { cache().sweepOlderThan(maxAge, now) } ?: 0.also { HLLog.cache.error("SWR cache sweep failed") }
    }

    suspend fun sweepKeepingNewest(maxRows: Int = defaultMaxRows): Int = withContext(isolation) {
        tryOrNull { cache().sweepKeepingNewest(maxRows) } ?: 0.also { HLLog.cache.error("SWR cache cap sweep failed") }
    }

    suspend fun foregroundMaintenanceSweep(
        maxAge: Double = 30.0 * 24 * 60 * 60,
        maxRows: Int = defaultMaxRows,
        now: Instant = HLClock.now(),
    ): Int = sweepOlderThan(maxAge, now) + sweepKeepingNewest(maxRows)

    /** Stored, then fresh. Asks the server only when the stored one is old, missing, or [forceRevalidate] says so. */
    fun <T : Any> observe(
        key: CacheKey,
        serializer: KSerializer<T>,
        forceRevalidate: Boolean = false,
        intent: RefreshIntent = RefreshIntent.system,
        fetch: suspend () -> T,
    ): Flow<SWRState<T>> = flow {
        val epoch = sessionEpoch
        val cached = withContext(isolation) { landedRow<T>(key) } ?: storedRow(key, serializer)
        // The row belongs to a session that ended while it was read.
        if (sessionEpoch != epoch) return@flow
        emit(if (cached == null) SWRState.Empty else SWRState.Cached(cached.value, HLClock.now().timeIntervalSince(cached.updatedAt)))
        if (cached != null && !reachability.isCurrentlyOnline()) return@flow
        if (!forceRevalidate && cached != null && !cached.isStale(per = key)) {
            emit(SWRState.Fresh(cached.value))
            return@flow
        }
        val state = try {
            SWRState.Fresh(withContext(isolation) { revalidateSingleFlight(key, serializer, epoch, intent, seen(cached, forceRevalidate), fetch) })
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (error: Exception) {
            // After a sign-out neither the failure nor the last known value of the account before goes into a cleared store.
            if (sessionEpoch != epoch) return@flow
            val failure = error as? HLError ?: HLError.Unknown(error.toString())
            // An answer that is a refusal or a breakdown is not "no connection": only then the last value still stands.
            SWRState.Failed(failure, lastKnown = cached?.value.takeIf { failure.isUnanswered })
        }
        emit(state)
    }

    inline fun <reified T : Any> observe(
        key: CacheKey,
        forceRevalidate: Boolean = false,
        intent: RefreshIntent = RefreshIntent.system,
        noinline fetch: suspend () -> T,
    ): Flow<SWRState<T>> = observe(key, serializer<T>(), forceRevalidate, intent, fetch)

    /** Decoding a year of readings takes a while. It does not hold up the others. */
    internal suspend fun <T : Any> storedRow(key: CacheKey, serializer: KSerializer<T>): Cached<T>? {
        val raw = withContext(isolation) {
            if (key.persistentHash in outdatedHere) return@withContext null
            cache().readPayload(key)?.takeUnless { row -> row.isInAnotherLanguage && key.hashesInOtherLanguages.any { it in outdatedHere } }
        } ?: return null
        val value = withContext(Dispatchers.Default) { SWRCache.decodePayload(raw.value, key, serializer) } ?: return null
        withContext(isolation) { handedOut += key.persistentHash }
        return Cached(value, raw.updatedAt, raw.isInAnotherLanguage)
    }

    private fun seen(cached: Cached<*>?, forceRevalidate: Boolean): Seen? = if (forceRevalidate) null else Seen(cached?.updatedAt)

    /** [servesRowFresherThan] is null for a caller that insists. Any other is content with what someone else fetched since. */
    private suspend fun <T : Any> revalidateSingleFlight(
        key: CacheKey,
        serializer: KSerializer<T>,
        epoch: Int,
        intent: RefreshIntent = RefreshIntent.system,
        servesRowFresherThan: Seen? = null,
        fetch: suspend () -> T,
    ): T {
        // The caller's session, taken when it started: one that ended while the caller looked at its row asks the server for nothing.
        requireSession(epoch, key)
        if (servesRowFresherThan != null) {
            fresherRow(key, serializer, than = servesRowFresherThan.updatedAt)?.let { row ->
                logRefresh(mode = "served", key)
                return row
            }
        }
        val hash = key.persistentHash
        val onStack = currentCoroutineContext()[KeysOnStack]?.keys.orEmpty()
        if (hash in onStack) return fetchAndWriteThrough(key, serializer, epoch, fetch)
        val existing = inflight[hash]
        if (existing != null) {
            val value = when (intent) {
                RefreshIntent.system -> existing.value()
                // Too long: ask again. The first request goes on for the others.
                RefreshIntent.userInitiated -> attach(existing, within = userInitiatedAttachBound) ?: run {
                    logRefresh(mode = "issued", key)
                    return fetchAndWriteThrough(key, serializer, epoch, fetch)
                }
            }
            logRefresh(mode = "attached", key)
            @Suppress("UNCHECKED_CAST")
            return value as T
        }
        logRefresh(mode = "winner", key)
        val task = tasks.async(KeysOnStack(onStack + hash)) { fetchAndWriteThrough(key, serializer, epoch, fetch) }
        inflight[hash] = task
        inflightCount.value = inflight.size
        try {
            return task.value()
        } finally {
            if (inflight[hash] === task) inflight.remove(hash)
            inflightCount.value = inflight.size
        }
    }

    /** How many requests are on their way, for the line that says so. */
    val inflightCounts: StateFlow<Int>
        get() = inflightCount

    internal fun finishPendingWrite(id: UUID) {
        pendingWrites.remove(id)
        pendingWriteHashes.remove(id)
        forgetLanded(writtenBy = id)
    }

    /** For tests: waits until every row is on the shelf. */
    internal suspend fun drainPendingWrites() = withContext(isolation) {
        while (pendingWrites.isNotEmpty()) pendingWrites.values.toList().forEach { it.join() }
    }

    /** Stores a value the app itself changed. */
    suspend fun <T : Any> writeThrough(key: CacheKey, serializer: KSerializer<T>, value: T) = withContext(isolation) {
        bumpWriteGeneration(key)
        noteCurrent(key)
        detachInflight(listOf(key))
        settlePendingWrites(listOf(key))
        tryOrNull { cache().write(key, payload = hlJson.encodeToString(serializer, value).encodeToByteArray()) }
            ?: HLLog.cache.warning("Cache writeThrough failed for ${key.canonicalString}")
    }

    suspend inline fun <reified T : Any> writeThrough(key: CacheKey, value: T) = writeThrough(key, serializer<T>(), value)

    /** Only what is stored. Asks nobody. Null after a sign-out while the row was read: it belongs to the account before. */
    suspend fun <T : Any> peek(key: CacheKey, serializer: KSerializer<T>): Cached<T>? = withContext(isolation) {
        val epoch = sessionEpoch
        storedRow(key, serializer).takeIf { epoch == sessionEpoch }
    }

    suspend inline fun <reified T : Any> peek(key: CacheKey): Cached<T>? = peek(key, serializer<T>())

    /** One value: the stored one while it is fresh or there is no network, else the server's. */
    suspend fun <T : Any> fetchCachingFirst(
        key: CacheKey,
        serializer: KSerializer<T>,
        forceRevalidate: Boolean = false,
        fetch: suspend () -> T,
    ): T = withContext(isolation) {
        val epoch = sessionEpoch
        val cached = landedRow<T>(key) ?: storedRow(key, serializer)
        requireSession(epoch, key)
        if (!forceRevalidate && cached != null && !cached.isStale(per = key)) return@withContext cached.value
        val isOnline = reachability.isCurrentlyOnline()
        requireSession(epoch, key)
        if (cached != null && !isOnline) return@withContext cached.value
        revalidateSingleFlight(key, serializer, epoch, servesRowFresherThan = seen(cached, forceRevalidate), fetch = fetch)
    }

    suspend inline fun <reified T : Any> fetchCachingFirst(
        key: CacheKey,
        forceRevalidate: Boolean = false,
        noinline fetch: suspend () -> T,
    ): T = fetchCachingFirst(key, serializer<T>(), forceRevalidate, fetch)

    internal fun handedOut(key: CacheKey) {
        handedOut += key.persistentHash
    }

    /** Marks as handed out and up to date. */
    internal fun noteCurrent(key: CacheKey) {
        handedOut += key.persistentHash
        outdatedHere -= key.persistentHash
    }

    /** What the person deleted for good leaves nothing to fall back on. */
    suspend fun remove(keys: List<CacheKey>) {
        invalidate(keys)
        withContext(isolation) { tryOrNull { cache().remove(keys) } ?: HLLog.cache.warning("Cache remove failed") }
    }

    /**
     * What was deleted on the server leaves the stored lists at once: they are
     * all that a start without a connection shows. Then as after any change.
     */
    suspend fun dropEntries(ids: Collection<String>, from: List<CacheKey>, idField: String = "id") {
        withContext(isolation) {
            // What is on its way still has the entry.
            from.forEach(::bumpWriteGeneration)
            settlePendingWrites(from)
            for (key in from) {
                val row = tryOrNull { cache().readPayload(key) } ?: continue
                val left = withContext(Dispatchers.Default) { StoredEntries.without(ids, row.value, idField) } ?: continue
                tryOrNull { cache().write(key, left, at = row.updatedAt) } ?: remove(listOf(key))
            }
        }
        invalidate(from)
    }

    /** After a change: the next read asks the server. The rows stay for a start without a connection. */
    suspend fun invalidate(keys: List<CacheKey>) = withContext(isolation) {
        // A view that just loaded loads again after a change.
        DataChangeEpoch.bump()
        keys.forEach(::bumpWriteGeneration)
        outdatedHere += keys.map { it.persistentHash }.filter { it in handedOut }
        detachInflight(keys)
        settlePendingWrites(keys)
        tryOrNull { cache().invalidate(keys) } ?: HLLog.cache.warning("Cache invalidate failed")
    }

    /**
     * Who reads after a write never joins a request from before it: that one
     * answers with the old state. It goes on for those who wait for it already,
     * and the count of the writes keeps it off the shelf.
     */
    private fun detachInflight(keys: List<CacheKey>) {
        keys.forEach { inflight.remove(it.persistentHash) }
        inflightCount.value = inflight.size
    }

    /**
     * Every row goes: on sign-out, on another server. The next account must not
     * see one of them, so what cannot be emptied is thrown away with its file.
     */
    suspend fun invalidateAll() = withContext(isolation) {
        DataChangeEpoch.bump()
        // The session ends before the rows go.
        sessionEpoch += 1
        landed.clear()
        fetchedAt.clear()
        handedOut.clear()
        outdatedHere.clear()
        inflight.values.forEach { it.cancel() }
        inflight.clear()
        inflightCount.value = 0
        // A row that is already being written would land after the emptying.
        val drainingWrites = pendingWrites.values.toList()
        pendingWrites.clear()
        pendingWriteHashes.clear()
        drainingWrites.forEach { it.cancel() }
        drainingWrites.forEach { it.join() }
        repeat(2) {
            if (tryOrNull { cache().invalidateAll() } != null) return@withContext
            HLLog.cache.warning("Cache invalidateAll failed")
        }
        val rebuilt = rebuildCache()
        cacheState = tasks.async { rebuilt }
    }

    companion object {
        /** Months of daily rows for every metric are far fewer. */
        const val defaultMaxRows = 4000
    }
}

// omitted: pending, resolved: the cache opens in one lazy coroutine
// inlined: decodeOffActor: `stored` decodes on Dispatchers.Default
// inlined: resolveCache: cache()
