package dev.healthlog.android.services

import dev.healthlog.android.util.HLClock
import dev.healthlog.android.util.timeIntervalSince
import java.time.Instant
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.withContext

/** One refresh at a time. A refresh token is good once: a second use ends every session of the device. */
class RefreshCoordinator(
    private val refresh: suspend () -> RefreshOutcome,
    /** Seconds after a rotation in which a late caller is told "refreshed" without another one. */
    private val graceWindow: Double = 10.0,
    private val now: () -> Instant = { HLClock.now() },
    dispatcher: CoroutineDispatcher = Dispatchers.Default,
) {
    constructor(auth: AuthService) : this(refresh = { auth.refresh() })

    private val isolation = dispatcher.limitedParallelism(1)
    private val tasks = CoroutineScope(SupervisorJob() + isolation)
    private var inFlight: Deferred<RefreshOutcome>? = null
    private var lastRefreshedAt: Instant? = null

    suspend fun attemptRefresh(): RefreshOutcome = withContext(isolation) {
        inFlight?.let { running -> return@withContext withContext(NonCancellable) { running.await() } }
        lastRefreshedAt?.let { if (now().timeIntervalSince(it) < graceWindow) return@withContext RefreshOutcome.refreshed }
        val task = tasks.async { refresh() }
        inFlight = task
        val result = withContext(NonCancellable) { task.await() }
        inFlight = null
        if (result == RefreshOutcome.refreshed) lastRefreshedAt = now()
        result
    }
}
