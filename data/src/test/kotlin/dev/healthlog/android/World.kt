package dev.healthlog.android

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import dev.healthlog.android.repositories.OutboxQueue
import dev.healthlog.android.repositories.OutboxStore
import dev.healthlog.android.repositories.PlainOutboxPayloads
import dev.healthlog.android.services.APIClient
import dev.healthlog.android.services.AuthService
import dev.healthlog.android.services.InMemoryKeychain
import dev.healthlog.android.services.KeychainKey
import dev.healthlog.android.util.APIRetryClock
import dev.healthlog.android.util.AppEnvironment
import dev.healthlog.android.util.HLClock
import dev.healthlog.android.util.RecentFailureLog
import dev.healthlog.android.util.absoluteString
import java.util.concurrent.CopyOnWriteArrayList

val context: Context
    get() = ApplicationProvider.getApplicationContext()

/** The device of the iOS recordings, see `tools/requests`. */
fun keychain(server: TestServer, signedIn: Boolean = true) = InMemoryKeychain(
    mapOf(KeychainKey.serverURL to server.baseURL.absoluteString, KeychainKey.deviceID to "device-1") +
        if (signedIn) {
            mapOf(KeychainKey.authToken to "bearer-1", KeychainKey.refreshToken to "refresh-1", KeychainKey.userID to "hermetic-user")
        } else {
            emptyMap()
        },
)

fun environment(server: TestServer) =
    AppEnvironment(baseURL = server.baseURL, bundleID = "dev.healthlog.app", appVersion = "1.7.0", buildNumber = "1")

/** The services below the stores, against [server]. */
class World(server: TestServer, signedIn: Boolean = true, onUnauthorized: (suspend () -> Unit)? = null) {
    val keychain = keychain(server, signedIn)

    /** Seconds the client would have waited between two attempts. */
    val waits = CopyOnWriteArrayList<Double>()
    val failureLog = RecentFailureLog()
    val api = APIClient(
        environment = environment(server),
        keychain = keychain,
        onUnauthorized = onUnauthorized,
        failureLog = failureLog,
        retryClock = APIRetryClock(now = { HLClock.now() }, sleep = { waits += it / 1e9 }),
    )
    val outbox = OutboxQueue(
        OutboxStore.makeInMemory(context, PlainOutboxPayloads()),
        currentOwnerProvider = { keychain.getString(KeychainKey.userID) ?: keychain.getString(KeychainKey.lastSessionUserID) },
    )
    val auth = AuthService(api, keychain)
}
