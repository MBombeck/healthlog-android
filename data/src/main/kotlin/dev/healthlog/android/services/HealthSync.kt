package dev.healthlog.android.services

import android.content.Intent
import androidx.activity.result.contract.ActivityResultContract
import dev.healthlog.android.util.localized
import java.time.Instant
import kotlinx.coroutines.flow.Flow

/**
 * The health data of this phone, as far as the setup and the pages need it.
 * `:platform` has Health Connect and the sync behind it. On iOS this is
 * `HealthKitServiceProtocol` with the uploads around it.
 */
interface HealthSync {
    enum class Readiness {
        ready,

        /** Health Connect is missing or too old. The Play Store helps. */
        needsStore,

        /** This phone cannot run it. */
        unsupported,
    }

    /** What became of the question to connect. */
    enum class Connection {
        connected,

        /** The person closed the browser. Nothing changed. */
        cancelled,

        /** The server is older than 1.50 or has the sync switched off. */
        notSupported,
        failed,
    }

    fun readiness(): Readiness

    /** Where Health Connect is installed or updated, the best way first. */
    fun storePages(): List<Intent>

    /** Whether this phone has its own key to the server for [ownerID]. */
    suspend fun isConnected(ownerID: String?): Boolean

    /** Gets that key: over the server's own page in the browser, which knows who is signed in there. */
    suspend fun connect(ownerID: String): Connection

    /** What Health Connect is asked for: what this server takes and this phone has. Null when the server does not say. */
    suspend fun permissions(includingCycle: Boolean): Set<String>?

    /** The one dialog of Health Connect. Answers what is allowed now. */
    val permissionContract: ActivityResultContract<Set<String>, Set<String>>

    /** What is allowed now, also after a visit to the settings of Health Connect. */
    suspend fun grantedPermissions(): Set<String>

    /** Whether one kind of value among [granted] can be read. */
    fun readsAnything(granted: Set<String>): Boolean

    /** Where Health Connect itself is asked, once its dialog no longer comes up. */
    fun settingsPage(): Intent

    /** From here on the phone reads and sends, now and every hour. */
    suspend fun begin(includingCycle: Boolean)

    /** The person signed in, or comes back to a session. Whoever was here before and is somebody else loses the connection. */
    suspend fun sessionBegan(ownerID: String)

    /** Until somebody is signed in again nothing is read. */
    fun sessionEnded()

    /** Forgets the connection and all of its progress. What the server has stays there. [tellsServer] while there is a session: then the phone leaves its list. */
    suspend fun disconnect(tellsServer: Boolean = true)

    /** The app came to the front. */
    suspend fun appOpened()

    val progress: Flow<HealthSyncProgress>

    /** Reads and sends now, with what is still missing of the history. */
    suspend fun syncNow()

    /** Ends the run at work. The next hourly one goes on from there. */
    suspend fun stop()

    /** What somebody can switch on and off, as far as this server takes it. Nothing while the phone is not connected. */
    suspend fun groups(): List<Group>

    /** Switched off, nothing of it goes out any more. Switched on, it is read once Health Connect was asked, see `HealthAccessRequest`. */
    suspend fun setGroup(kind: Group.Kind, isOn: Boolean)

    /** Swift: `limitedHistoryStart`. Whoever does not allow the older data shares the last 30 days, whatever start was chosen. */
    suspend fun isHistoryLimited(): Boolean

    data class Group(
        val kind: Kind,
        val isOn: Boolean,
        /** Health Connect lets some of it be read. */
        val isAllowed: Boolean,
    ) {
        enum class Kind { activity, body, sleep, nutrition, cycle }
    }

    // MARK: The separate sync app

    /** HealthLog Sync is on this phone. Two apps would send the same values. */
    fun isSyncAppInstalled(): Boolean

    /** Android's own question whether it may go. */
    fun removeSyncAppPage(): Intent

    /** It is gone. Its row on the server goes too, or somebody would be told in a few days that a phone fell silent. */
    suspend fun forgetSyncApp()

    // MARK: What holds the app back in the background

    /** The worst thing in the way right now. Null once there is none, or somebody put it off. */
    suspend fun obstacle(): Obstacle?

    /** The ways out of [obstacle], the best first. A page can be missing on a phone. */
    fun fix(obstacle: Obstacle): List<Intent>
    suspend fun putOff(obstacle: Obstacle)

    enum class Obstacle {
        /** The battery use of the app is restricted. */
        blocked,

        /** Android saves battery on this app. */
        optimised,

        /** Samsung puts an app nobody opens to sleep. */
        samsung,

        /** Xiaomi starts an app by itself only with its permission. */
        autostart,

        /** Android takes the permissions of an app nobody opens. */
        unused,
        ;

        /** Nothing has stopped yet. */
        val canWait: Boolean
            get() = this != blocked
    }

    companion object {
        /** In the `features` of `GET /api/version` of a server that takes health data from a phone. */
        const val serverFeature = "health-connect.sync"
    }
}

/** Where the sync stands. */
data class HealthSyncProgress(
    val isConnected: Boolean = false,
    val isRunning: Boolean = false,
    /** The history is still being read for the first time. */
    val isFirstImport: Boolean = false,
    /** Kinds of values whose history is in, of [total]. */
    val done: Int = 0,
    val total: Int = 0,
    val lastSuccessAt: Instant? = null,
    val problem: Problem? = null,
) {
    /** What only the person can settle. Everything else the sync gets past by itself. */
    enum class Problem {
        /** The key of this phone is gone: taken away on the server, or lost with a restored backup. */
        disconnected,

        /** Health Connect gives nothing any more. */
        notAllowed,

        /** Not while the app is closed. */
        noBackground,
        healthConnectMissing,
        appTooOld,
        ;

        /** What to say about it, on a page and in a notification. */
        val message: String
            get() = when (this) {
                disconnected -> localized("android.health.problem.disconnected")
                notAllowed -> localized("android.health.problem.notAllowed")
                noBackground -> localized("android.health.problem.noBackground")
                healthConnectMissing -> localized("android.health.problem.healthConnect")
                appTooOld -> localized("android.health.problem.appTooOld")
            }
    }
}
