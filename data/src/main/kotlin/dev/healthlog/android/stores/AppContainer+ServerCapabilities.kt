package dev.healthlog.android.stores

import dev.healthlog.android.util.HLClock
import dev.healthlog.android.util.KnownServerVersion
import dev.healthlog.android.util.UserDefaults
import dev.healthlog.android.util.timeIntervalSince
import java.time.Instant
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * When the features of the server are read: right after a sign-in, and on the
 * way back to the app when the last read is an hour old. What depends on them
 * loads again when they differ from those it was loaded with, which are
 * remembered over a restart: a read that failed after the sign-in and a server
 * updated while the app was closed both count as a change.
 */
class ServerCapabilityFreshness(private val defaults: UserDefaults) {
    /** When this process last read them. */
    var readAt: Instant? = null
        private set

    /** Moves with every server change: a reload that ends after it belongs to the server before. */
    private var epoch = 0

    /** The read of a way back that is under way. The next one waits for it instead of asking beside it. */
    private var running: Job? = null

    /** What the pages were last loaded with. Null while this install has applied none for its server. */
    val appliedFeatures: Set<String>?
        get() = defaults.stringArray(forKey = appliedFeaturesKey)?.toSet()

    fun isStale(at: Instant): Boolean {
        val readAt = readAt ?: return true
        return at.timeIntervalSince(readAt) >= staleAfter || readAt > at
    }

    /** With none applied yet every read is a change. */
    fun isChange(features: List<String>): Boolean = appliedFeatures != features.toSet()

    /** A sign-in: should its own read fail, the next way back reads again. */
    fun expire() {
        readAt = null
    }

    /** Another server: nothing applied belongs to it. */
    fun forget() {
        epoch += 1
        readAt = null
        defaults.removeObject(forKey = appliedFeaturesKey)
    }

    suspend fun refreshAfterSignIn(now: Instant, read: suspend () -> List<String>?, reload: suspend () -> Unit) {
        expire()
        val features = read() ?: return
        apply(features, at = now, reload)
    }

    suspend fun refreshIfStale(now: Instant, read: suspend () -> List<String>?, reload: suspend () -> Unit) {
        // One under way may still fail: then this way back asks itself.
        while (true) (running ?: break).join()
        if (!isStale(at = now)) return
        val run = Job()
        running = run
        try {
            val features = read() ?: return
            if (isChange(features)) apply(features, at = now, reload) else readAt = now
        } finally {
            // Before whoever waits resumes.
            running = null
            run.complete()
        }
    }

    /** The features count as applied once the pages have loaded with them: a reload that was cut short is still owed, and the next way back makes it up. */
    private suspend fun apply(features: List<String>, at: Instant, reload: suspend () -> Unit) {
        val started = epoch
        readAt = at
        try {
            reload()
        } catch (cancelled: CancellationException) {
            if (started == epoch) readAt = null
            throw cancelled
        }
        if (started != epoch) return
        if (!currentCoroutineContext().isActive) {
            readAt = null
            return
        }
        defaults.set(features.toSet().sorted(), forKey = appliedFeaturesKey)
    }

    companion object {
        /** Seconds. */
        const val staleAfter = 60.0 * 60

        /** Sorted. */
        const val appliedFeaturesKey = "hl.server.appliedFeatures"
    }
}

/** Right after a sign-in. */
suspend fun AppContainer.refreshServerCapabilitiesAfterSignIn(now: Instant = HLClock.now()) =
    capabilityFreshness.refreshAfterSignIn(now, read = { refreshMedicationSlotGate() }, reload = { reloadCapabilityDependents() })

/** Asks only while this phone has never read what its server can do. */
suspend fun AppContainer.knowServerCapabilities() {
    if (defaults.string(forKey = KnownServerVersion.defaultsKey) == null) refreshMedicationSlotGate()
}

/** The app comes back. Also makes up for a sign-in whose own read failed. */
suspend fun AppContainer.refreshServerCapabilitiesIfStale(now: Instant = HLClock.now()) =
    capabilityFreshness.refreshIfStale(now, read = { refreshMedicationSlotGate() }, reload = { reloadCapabilityDependents() })

/** The pages that read the features when they load: the morning read of the start page, and what today shows of the medications. */
suspend fun AppContainer.reloadCapabilityDependents() = coroutineScope {
    launch { overview.dailyDigestStore.reloadAfterCapabilityChange() }
    launch { medicationsStore.load(force = true) }
    Unit
}

// omitted: shared: `AppContainer.capabilityFreshness`
// omitted: relay, push, pushRelay, notifications: the relay for notifications is not in this app
// omitted: serverReadFence, server, lease: refreshMedicationSlotGate does not outlive the pass that asked for it, it is cancelled with it
