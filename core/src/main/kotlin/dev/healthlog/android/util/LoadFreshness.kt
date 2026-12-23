package dev.healthlog.android.util

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import java.time.Instant
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.isActive

/** Counts every cache invalidation in this process: a write, a sync with new rows, a sign-out. */
object DataChangeEpoch {
    private val counter = AtomicInteger()

    val current: Int
        get() = counter.get()

    fun bump() {
        counter.incrementAndGet()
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
    fun stamp(key: String, untilNetworkReturns: Boolean = false) {
        val provisional = untilNetworkReturns || !network.isOnline
        stamps[key] = Stamp(now(), DataChangeEpoch.current, if (provisional) network.count else null)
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
            val arrived = load()
            if (!currentCoroutineContext().isActive) return
            if (arrived) {
                stamp(key)
                return
            }
            open.add(key)
        } while (networkEpoch != network.count)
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
