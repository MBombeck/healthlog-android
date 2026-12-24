package dev.healthlog.android.stores

import android.content.Intent
import dev.healthlog.android.models.HealthKitBackfillWindow
import dev.healthlog.android.services.HealthKitBackfillWindowStorage
import dev.healthlog.android.services.HealthSync
import dev.healthlog.android.util.UserDefaults

/** What only a page can do for [HealthAccessRequest]. */
interface HealthAccessPhone {
    /** Waits until the app is in front and nothing covers it. The browser takes longer than the lock of the app waits. */
    suspend fun front()

    /** Opens the first of [pages] this phone has. */
    fun open(pages: List<Intent>)

    /** Shows the dialog of Health Connect and waits for the answer. */
    suspend fun ask(permissions: Set<String>): Set<String>

    /** Shows [page] and waits until the person is back. */
    suspend fun visit(page: Intent)
}

/**
 * From the tap on "Connect to Health Connect" to the first run: the key to the
 * server, the dialog of the system, and at last the separate sync app, which
 * hands over only once this one can take its place. On iOS all of it is one
 * call of `requestAuthorization`.
 */
class HealthAccessRequest(private val sync: HealthSync, private val phone: HealthAccessPhone, private val defaults: UserDefaults) {
    enum class Answer {
        /** The values come, from this app or as before from the separate one. */
        granted,

        /** The person allowed nothing. */
        declined,

        /** It did not get as far as an answer. */
        failed,
    }

    /** [isCurrent]: [ownerID] is still signed in. Whoever comes back to a locked app can also sign out there. */
    suspend fun run(ownerID: String, window: HealthKitBackfillWindow, includingCycle: Boolean, isCurrent: () -> Boolean = { true }): Answer {
        when (sync.readiness()) {
            HealthSync.Readiness.ready -> Unit
            HealthSync.Readiness.needsStore -> {
                phone.open(sync.storePages())
                return Answer.failed
            }
            HealthSync.Readiness.unsupported -> return Answer.failed
        }
        if (!sync.isConnected(ownerID) && !connects(ownerID)) return Answer.failed
        var wanted = sync.permissions(includingCycle)
        // The server took the key away, and no run has met that yet: a new one, once.
        if (wanted == null && !sync.isConnected(ownerID) && connects(ownerID)) wanted = sync.permissions(includingCycle)
        if (wanted == null) return Answer.failed
        phone.front()
        if (!isCurrent()) return Answer.failed
        val granted = phone.ask(wanted)
        if (!isCurrent()) return Answer.failed
        // Answered, whatever the answer: a "no" is one, and nobody is asked again at the next sign-in.
        HKReadiness.markAuthorizationRequested(ownerID, defaults)
        if (!sync.readsAnything(granted)) return Answer.declined
        // Before the first run: it reads the start once and never asks again.
        HealthKitBackfillWindowStorage.persist(window, userId = ownerID, defaults = defaults)
        if (sync.isSyncAppInstalled()) {
            phone.front()
            if (!isCurrent()) return Answer.failed
            phone.visit(sync.removeSyncAppPage())
            if (sync.isSyncAppInstalled()) {
                // It stays, so it goes on sending. One of the two has to be quiet.
                sync.disconnect()
                return Answer.granted
            }
            sync.forgetSyncApp()
        }
        sync.begin(includingCycle)
        return Answer.granted
    }

    private suspend fun connects(ownerID: String): Boolean = when (sync.connect(ownerID)) {
        HealthSync.Connection.connected -> true
        HealthSync.Connection.cancelled, HealthSync.Connection.notSupported, HealthSync.Connection.failed -> false
    }
}
