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
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.withContext

interface ReachabilityProviding {
    val isOnlineStream: Flow<Boolean>
    suspend fun isCurrentlyOnline(): Boolean

    /** The interface is up and the server answered. */
    suspend fun confirmedReachable(): Boolean = isCurrentlyOnline()
}

/** What `NWPath` is on iOS: whether there is a network, and which one. */
data class NetworkPath(val isSatisfied: Boolean, val network: String? = null)

/** What `NWPathMonitor` is on iOS: tells [onUpdate] the path, now and after each change. */
fun interface NetworkPathMonitor {
    fun start(onUpdate: (path: NetworkPath) -> Unit)
}

/** An actor in Swift. */
class Reachability(
    private val monitor: NetworkPathMonitor,
    /** Seconds an answer of the probe counts for the next one who asks. */
    private val probeTTL: Double = 10.0,
    private val clock: () -> Instant = { HLClock.now() },
    dispatcher: CoroutineDispatcher = Dispatchers.Default,
) : ReachabilityProviding {
    private val isolation = dispatcher.limitedParallelism(1)
    private val tasks = CoroutineScope(SupervisorJob() + isolation)
    private val currentlyOnline = MutableStateFlow(true)
    private var started = false

    /** Set once the client exists. Without it the interface alone decides. */
    private var probe: (suspend () -> Boolean)? = null
    private var lastProbeResult: Boolean? = null
    private var lastProbeAt: Instant? = null

    /** What the monitor said last. */
    private var lastPath: NetworkPath? = null

    /** A second caller joins the probe on its way instead of sending its own. */
    private var probeInFlight: Deferred<Boolean>? = null

    private fun startIfNeeded() {
        synchronized(this) {
            if (started) return
            started = true
        }
        monitor.start(::update)
    }

    private fun update(path: NetworkPath) {
        currentlyOnline.value = path.isSatisfied
        // A change of the interface ends what the last probe said.
        if (invalidatesVerdict(previous = lastPath, next = path)) {
            lastProbeResult = null
            lastProbeAt = null
        }
        lastPath = path
    }

    override val isOnlineStream: Flow<Boolean>
        get() {
            startIfNeeded()
            return currentlyOnline
        }

    override suspend fun isCurrentlyOnline(): Boolean {
        startIfNeeded()
        return currentlyOnline.value
    }

    fun setProbe(probe: suspend () -> Boolean) {
        this.probe = probe
    }

    override suspend fun confirmedReachable(): Boolean = withContext(isolation) {
        startIfNeeded()
        if (!currentlyOnline.value) return@withContext false
        val probe = probe ?: return@withContext true
        val last = lastProbeResult
        val at = lastProbeAt
        if (last != null && at != null && clock().timeIntervalSince(at) < probeTTL) return@withContext last
        val running = probeInFlight
        val result = if (running != null) {
            withContext(NonCancellable) { running.await() }
        } else {
            val own = tasks.async { probe() }
            probeInFlight = own
            withContext(NonCancellable) { own.await() }.also { probeInFlight = null }
        }
        // The path may have changed meanwhile. Keep only what still fits.
        if (currentlyOnline.value) {
            lastProbeResult = result
            lastProbeAt = clock()
        }
        result && currentlyOnline.value
    }

    companion object {
        /**
         * The first word of the monitor only names the network the app already runs on, and often comes just after the
         * first probe of a start; the same word twice is no change either.
         */
        fun <Path> invalidatesVerdict(previous: Path?, next: Path): Boolean = previous != null && previous != next
    }
}
