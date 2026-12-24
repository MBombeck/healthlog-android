package dev.healthlog.android.stores

import android.content.Intent
import dev.healthlog.android.models.HealthKitBackfillWindow
import dev.healthlog.android.services.HealthKitBackfillWindowStorage
import dev.healthlog.android.services.HealthSync
import dev.healthlog.android.util.UserDefaults

/** What only a page can do for [HealthAccessRequest]. */
interface HealthAccessPhone {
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

    suspend fun run(ownerID: String, window: HealthKitBackfillWindow, includingCycle: Boolean): Answer {
        when (sync.readiness()) {
            HealthSync.Readiness.ready -> Unit
            HealthSync.Readiness.needsStore -> {
                phone.open(sync.storePages())
                return Answer.failed
            }
            HealthSync.Readiness.unsupported -> return Answer.failed
        }
        if (!sync.isConnected(ownerID)) {
            when (sync.connect(ownerID)) {
                HealthSync.Connection.connected -> Unit
                HealthSync.Connection.cancelled, HealthSync.Connection.notSupported, HealthSync.Connection.failed -> return Answer.failed
            }
        }
        val wanted = sync.permissions(includingCycle) ?: return Answer.failed
        val granted = phone.ask(wanted)
        // Answered, whatever the answer: a "no" is one, and nobody is asked again at the next sign-in.
        HKReadiness.markAuthorizationRequested(ownerID, defaults)
        if (!sync.readsAnything(granted)) return Answer.declined
        // Before the first run: it reads the start once and never asks again.
        HealthKitBackfillWindowStorage.persist(window, userId = ownerID, defaults = defaults)
        if (sync.isSyncAppInstalled()) {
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
}
