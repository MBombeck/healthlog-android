package dev.healthlog.android.stores

import dev.healthlog.android.util.HLClock
import dev.healthlog.android.util.KnownServerVersion
import dev.healthlog.android.util.UserDefaults
import dev.healthlog.android.util.timeIntervalSince
import java.time.Instant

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

    /** Null while this install has applied none for its server. */
    val appliedFeatures: Set<String>?
        get() = defaults.stringArray(forKey = appliedFeaturesKey)?.toSet()

    fun isStale(at: Instant): Boolean {
        val readAt = readAt ?: return true
        return at.timeIntervalSince(readAt) >= staleAfter || readAt > at
    }

    /** Notes a read. True when it differs from the last one applied. */
    fun note(features: List<String>, at: Instant): Boolean {
        val next = features.toSet()
        val changed = appliedFeatures != next
        defaults.set(next.sorted(), forKey = appliedFeaturesKey)
        readAt = at
        return changed
    }

    /** A sign-in: should its own read fail, the next way back reads again. */
    fun expire() {
        readAt = null
    }

    /** Another server: nothing applied belongs to it. */
    fun forget() {
        readAt = null
        defaults.removeObject(forKey = appliedFeaturesKey)
    }

    suspend fun refreshAfterSignIn(now: Instant, read: suspend () -> List<String>?, reload: suspend () -> Unit) {
        expire()
        val features = read() ?: return
        note(features, at = now)
        reload()
    }

    suspend fun refreshIfStale(now: Instant, read: suspend () -> List<String>?, reload: suspend () -> Unit) {
        if (!isStale(at = now)) return
        val features = read() ?: return
        if (note(features, at = now)) reload()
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

/** The capabilities of the medications and the slot gate decide what today shows. The morning read and the relay come with their packages. */
suspend fun AppContainer.reloadCapabilityDependents() = medicationsStore.load(force = true)

// omitted: shared: `AppContainer.capabilityFreshness`
