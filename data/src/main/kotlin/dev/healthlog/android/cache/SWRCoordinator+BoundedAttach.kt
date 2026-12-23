package dev.healthlog.android.cache

import dev.healthlog.android.services.HLLog
import dev.healthlog.android.util.HLError
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withTimeoutOrNull

/** How long someone who pulled the page down waits for a request that is already on its way. */
val SWRCoordinator.Companion.userInitiatedAttachBound: Duration
    get() = 1500.milliseconds

/** The value when it comes in time, its error when it fails in time, else null. [winner] goes on either way. */
internal suspend fun SWRCoordinator.attach(winner: Deferred<Any>, within: Duration): Any? = try {
    withTimeoutOrNull(within) { winner.await() }
} catch (cancellation: CancellationException) {
    currentCoroutineContext().ensureActive()
    throw HLError.Canceled
}

/** `winner` sent the request, `attached` used it, `issued` gave up waiting and sent its own. */
internal fun SWRCoordinator.logRefresh(mode: String, key: CacheKey) =
    HLLog.cache.info("swr-refresh mode=$mode key=${key.canonicalString}")

// omitted: AttachBox, finish, take: they let a wait end before the task does, which `withTimeoutOrNull` does by itself
