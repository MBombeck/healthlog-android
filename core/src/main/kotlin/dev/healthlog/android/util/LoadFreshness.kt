package dev.healthlog.android.util

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import java.time.Instant
import java.util.concurrent.atomic.AtomicInteger
import kotlin.coroutines.CoroutineContext
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.asContextElement
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext

/** Counts every cache invalidation in this process: a write, a sync with new rows, a sign-out. */
object DataChangeEpoch {
    private val counter = AtomicInteger()

    /** `@TaskLocal`: follows a load into everything it waits for. */
    private val ownBumpsHere = ThreadLocal<OwnBumps?>()

    /** The changes of the load that runs here, so it can tell them from those of others. */
    internal val ownBumps: OwnBumps?
        get() = ownBumpsHere.get()

    val current: Int
        get() = counter.get()

    fun bump() {
        counter.incrementAndGet()
        ownBumps?.add()
    }

    internal suspend fun <T> withOwnBumps(value: OwnBumps?, body: suspend () -> T): T = withContext(ownBumpsHere.asContextElement(value)) { body() }

    /** What a [Task] takes along from where it is started, as in Swift. */
    internal fun taskLocals(): CoroutineContext = ownBumpsHere.asContextElement()

    /** How often a load changed something itself. An outer load hears the changes of a load it waits for. */
    internal class OwnBumps(private val parent: OwnBumps?) {
        private val count = AtomicInteger()

        val value: Int
            get() = count.get()

        fun add() {
            count.incrementAndGet()
            parent?.add()
        }
    }
}

/**
 * Every return of the network in this process, and whether it is up right now.
 * A load that failed is asked again once the network is back.
 */
class NetworkReturn {
    /** How often the network came back. */
    var count by mutableIntStateOf(0)
        private set
    var isOnline = true
        private set

    /** A change from down to up is a return. */
    fun note(online: Boolean) {
        val returned = online && !isOnline
        isOnline = online
        if (returned) count += 1
    }

    /** The server answers only now, a while after the network came back. What failed in between is asked again. */
    fun noteServerReturn() {
        count += 1
    }

    companion object {
        val shared = NetworkReturn()
    }
}

/**
 * A load that just arrived is not run again because its view came back: on a
 * return to the tab, or after a page on top of it was closed.
 */
class LoadFreshness(private val now: () -> Instant = { HLClock.now() }, private val network: NetworkReturn = NetworkReturn.shared) {
    private data class Stamp(
        val finishedAt: Instant,
        val epoch: Int,
        /** Set on a stamp that stands only until the network returns. */
        val networkEpoch: Int?,
    )

    private val stamps = mutableMapOf<String, Stamp>()

    /** Keys whose last run ended without arriving. */
    private val open = mutableSetOf<String>()

    /** Whether [key] arrived within [within] seconds, with no data change since. */
    fun isFresh(key: String, within: Double = returnInterval): Boolean {
        val stamp = stamps[key]?.takeIf { it.epoch == DataChangeEpoch.current } ?: return false
        if (stamp.networkEpoch != null && stamp.networkEpoch != network.count) return false
        val age = now().timeIntervalSince(stamp.finishedAt)
        return age >= 0 && age < within
    }

    fun isOpen(key: String): Boolean = key in open

    /** A stamp taken offline, or with [untilNetworkReturns], stands only until the network is back. */
    fun stamp(key: String, untilNetworkReturns: Boolean = false): Unit = stamp(key, epoch = DataChangeEpoch.current, untilNetworkReturns = untilNetworkReturns)

    /**
     * [epoch] is the count the data of a load stands for: the one of its start
     * plus its own changes. What somebody else changed while it read was not in
     * what it read, so the view loads again.
     */
    private fun stamp(key: String, epoch: Int, untilNetworkReturns: Boolean = false) {
        val provisional = untilNetworkReturns || !network.isOnline
        stamps[key] = Stamp(now(), epoch, if (provisional) network.count else null)
        open.remove(key)
    }

    fun forget(key: String) {
        stamps.remove(key)
        open.remove(key)
    }

    fun keepOnly(key: String) {
        stamps.keys.retainAll { it == key }
        open.retainAll { it == key }
    }

    fun forgetAll() {
        stamps.clear()
        open.clear()
    }

    /** Runs [load] unless [key] is fresh. Only a load that arrived is stamped. */
    suspend fun run(key: String, within: Double = returnInterval, load: suspend () -> Boolean) {
        if (isFresh(key, within)) return
        do {
            val networkEpoch = network.count
            val startEpoch = DataChangeEpoch.current
            val own = DataChangeEpoch.OwnBumps(parent = DataChangeEpoch.ownBumps)
            val arrived = DataChangeEpoch.withOwnBumps(own) { load() }
            if (!currentCoroutineContext().isActive) return
            if (arrived) {
                stamp(key, epoch = startEpoch + own.value)
                return
            }
            open.add(key)
        } while (networkEpoch != network.count)
    }

    /** The load that goes on without its view, see [runOutlivingView]. */
    private var outliving: Pair<String, Job>? = null

    /**
     * [run] in a task the end of the caller does not reach. A caller that comes
     * back while the load of [key] still runs waits for that one; one with
     * another key cancels it, as a changed key of an effect does.
     */
    suspend fun runOutlivingView(key: String, within: Double = returnInterval, load: suspend () -> Boolean) {
        outliving?.let { (runningKey, running) ->
            if (runningKey == key && !running.isCancelled) {
                withContext(NonCancellable) { running.join() }
                return
            }
            running.cancel()
        }
        val task = OutlivingLoads.shared.start { run(key, within, load) }
        outliving = key to task
        withContext(NonCancellable) { task.join() }
        if (outliving?.second === task) outliving = null
    }

    companion object {
        /** Seconds a finished load stands for a view that comes back. */
        const val returnInterval = 5.0 * 60

        /** No error arrived, and so did a definite answer of the server: asking again on the way back would get the same. */
        fun arrived(vararg errors: HLError?): Boolean = errors.all { it?.leavesLoadOpen != true }

        fun arrived(despite: Throwable): Boolean = despite is HLError && !despite.leavesLoadOpen
    }
}

/** The request never got an answer, so the same load may succeed a moment later. */
val HLError.leavesLoadOpen: Boolean
    get() = when (this) {
        is HLError.Network, is HLError.Offline, is HLError.Canceled, is HLError.RateLimited,
        is HLError.IdempotencyReplayInFlight, is HLError.Unknown,
        -> true
        is HLError.Server -> status >= 500
        else -> false
    }

// omitted: hlFreshTask: a view modifier; it stands in HLFreshTask.kt of :designsystem, which draws
