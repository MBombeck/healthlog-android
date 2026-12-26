package dev.healthlog.android.stores

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.healthlog.android.models.ConnectionDetails
import dev.healthlog.android.models.ConnectionDraft
import dev.healthlog.android.models.ConnectionHealth
import dev.healthlog.android.models.ConnectionPlace
import dev.healthlog.android.models.ConnectionProvider
import dev.healthlog.android.models.ConnectionStage
import dev.healthlog.android.models.ConnectionStatus
import dev.healthlog.android.models.ConnectionTestResult
import dev.healthlog.android.models.FitbitRetirement
import dev.healthlog.android.models.ManualSyncState
import dev.healthlog.android.repositories.ConnectionRepository
import dev.healthlog.android.services.APIClientProtocol
import dev.healthlog.android.util.HLError
import dev.healthlog.android.util.URL
import dev.healthlog.android.util.tryOrNull
import kotlinx.coroutines.CancellationException

/**
 * One connection as its page shows it: how it stands and what can be done
 * about it. The same for every [ConnectionProvider].
 *
 * Nothing is kept on the phone: the state is that of the server and is read
 * again after every change. Keys and secrets pass through as arguments.
 *
 * An answer belongs to the account that asked. A sign-out moves [session] on,
 * and what was still on its way then is dropped.
 */
class ConnectionStore(
    private val repo: ConnectionRepository,
    /** Shows a page in the browser over the app and comes back once the person closed it. */
    private val openSignIn: suspend (URL) -> Unit = {},
) : LogoutClearable {
    val provider: ConnectionProvider = repo.provider

    var status: ConnectionStatus? by mutableStateOf(null)
        private set
    var isWorking by mutableStateOf(false)
        private set
    var error: HLError? by mutableStateOf(null)
        private set
    var lastTestResult: ConnectionTestResult? by mutableStateOf(null)
        private set

    /** What the last "Sync now" ended in. A failure stands in [error] alone, so it is said once. */
    var syncState: ManualSyncState by mutableStateOf(ManualSyncState.Idle)
        private set

    /** Dawarich: the places to choose the home place from. Null until read. */
    var places: List<ConnectionPlace>? by mutableStateOf(null)
        private set

    /** Dawarich: the home place chosen here. The server only says that one is chosen, not which. */
    var chosenHomeID: Int? by mutableStateOf(null)
        private set

    /** What the forms hold that is no secret. Here and not on the page: the lock takes the page down while the key is fetched in the browser. */
    var draft by mutableStateOf(ConnectionDraft())

    /** The sign-in was closed and the connection still waits for one. */
    var signInLeftNothing by mutableStateOf(false)
        private set

    /** The end of Fitbit. Always null for the others. */
    var retirement: FitbitRetirement? by mutableStateOf(null)
        private set

    /** Whether the server still lists Fitbit. Null until read and after a failed read. */
    var fitbitListed: Boolean? by mutableStateOf(null)
        private set
    var showsRemovalNotice by mutableStateOf(false)
        private set

    private var session = 0

    /** Counts the connections: a new one, a removed one and a sign-out each end what was read for the one before. */
    private var connection = 0

    // MARK: - State

    /** Null until the first read, so no row says "Connected" too early. */
    val isConnected: Boolean?
        get() = status?.connected
    val stage: ConnectionStage
        get() = ConnectionStage.of(provider, status, isRetired)
    val hasOwnApp: Boolean
        get() = status?.hasOwnApp(with = provider) ?: false

    /** The one thing to do about the connection. The server says "resume" for every paused source but has the route for a few; for the others connecting again lifts the pause. */
    val nextStep: ConnectionHealth.Action?
        get() {
            val action = status?.takeIf { it.connected && !isRetired }?.health?.action
            return if (action == ConnectionHealth.Action.resume && provider.resumePath == null) ConnectionHealth.Action.reconnect else action
        }

    /** Whether the step is entering the details again: the connection asks for a new start, or the key ends within days. */
    val needsNewDetails: Boolean
        get() = !provider.usesSignIn && isConnected == true &&
            (nextStep == ConnectionHealth.Action.reconnect || status?.keyExpiry?.needsNewKey == true)
    val needsSignIn: Boolean
        get() = stage == ConnectionStage.signIn || (provider.usesSignIn && nextStep == ConnectionHealth.Action.reconnect)

    suspend fun loadStatus() {
        val started = session
        error = null
        try {
            val read = repo.status()
            if (session != started) return
            status = read
            // Also when the web chose another instance meanwhile.
            if (read.homePlaceSet == false) chosenHomeID = null
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (failure: Exception) {
            if (session != started) return
            report(failure)
        }
        loadRetirement(startedIn = started)
    }

    // MARK: - Changes

    /** Whether the server took the change: a failed read after it stands in [error] but does not undo it. `false` as well once the person signed out. */
    private suspend fun change(work: suspend () -> Unit): Boolean {
        val started = session
        isWorking = true
        error = null
        signInLeftNothing = false
        try {
            work()
            if (session != started) return false
            loadStatus()
            return session == started
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (failure: Exception) {
            if (session == started) report(failure)
            return false
        } finally {
            if (session == started) isWorking = false
        }
    }

    private fun report(failure: Exception) {
        if (absorbRetirement(failure)) return
        val typed = failure.asHLError()
        if (typed !is HLError.Canceled) error = typed
    }

    /** Opens the sign-in and reads the state once it is closed, so the page is right without a pull. */
    suspend fun signIn(baseURL: URL?) {
        val page = baseURL?.let { provider.signInPage(on = it) } ?: return
        if (!change { openSignIn(page) } || error != null) return
        // A permission left out on purpose also asks for a sign-in; that one did arrive.
        signInLeftNothing = needsSignIn && (stage == ConnectionStage.signIn || status?.health?.state == ConnectionHealth.State.actionRequired)
    }

    /** Connects with an address and a key, or replaces them. Nothing known about the old connection holds for the new one. */
    suspend fun connect(details: ConnectionDetails): Boolean {
        if (!change { repo.connect(details) }) return false
        forgetConnection()
        loadPlaces()
        return true
    }

    suspend fun disconnect() {
        if (change { repo.disconnect() }) forgetConnection()
    }

    suspend fun resume() {
        if (provider.resumePath != null) change { repo.resume() }
    }

    suspend fun saveCredentials(clientId: String, clientSecret: String): Boolean {
        if (!change { repo.saveCredentials(clientId, clientSecret) }) return false
        draft = ConnectionDraft()
        return true
    }

    /** Removes the app of the person; the connection made with it ends too. */
    suspend fun deleteCredentials() {
        if (change { repo.deleteCredentials() }) forgetConnection()
    }

    /** What was said about a connection that is gone, and what was typed for the next one. */
    private fun forgetConnection() {
        connection += 1
        draft = ConnectionDraft()
        signInLeftNothing = false
        lastTestResult = null
        syncState = ManualSyncState.Idle
        places = null
        chosenHomeID = null
    }

    // MARK: - Fetch and test

    /** After "too soon" and "already running" nothing ran; after anything else the state is read again, because a refused key changes what the page asks for. */
    suspend fun syncNow() {
        val started = session
        isWorking = true
        error = null
        signInLeftNothing = false
        syncState = ManualSyncState.Running
        try {
            val result = repo.sync()
            if (session != started) return
            syncState = ManualSyncState.completed(result)
            loadStatus()
        } catch (cancellation: CancellationException) {
            if (session == started) syncState = ManualSyncState.Idle
            throw cancellation
        } catch (failure: Exception) {
            if (session != started) return
            if (absorbRetirement(failure)) {
                syncState = ManualSyncState.Idle
                return
            }
            val answer = ManualSyncState.classify(failure)
            syncState = answer ?: ManualSyncState.Idle
            if (answer?.nothingRan != true) loadStatus()
            if (session == started && answer == null) report(failure)
        } finally {
            if (session == started) isWorking = false
        }
    }

    /** A refused key or a silent service lands in [error]. */
    suspend fun testConnection() {
        if (provider.testPath == null) return
        val started = session
        isWorking = true
        error = null
        lastTestResult = null
        try {
            val result = repo.test()
            if (session == started) lastTestResult = result
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (failure: Exception) {
            if (session == started) report(failure)
        } finally {
            if (session == started) isWorking = false
        }
    }

    // MARK: - Dawarich: the home place

    /** Once per connection. Without them the page leaves the choice out, so a failed read says nothing of its own. */
    suspend fun loadPlaces() {
        if (provider != ConnectionProvider.dawarich || isConnected != true || places != null) return
        val asked = connection
        val read = tryOrNull { repo.places() }
        if (connection == asked) places = read
    }

    /** Shows the choice at once and then what the server stored. Only a choice it did not store goes back, and only on the same connection. */
    suspend fun saveHome(placeID: Int) {
        val previous = chosenHomeID
        val asked = connection
        chosenHomeID = placeID
        change {
            try {
                val stored = repo.saveHome(placeID)
                if (connection == asked) chosenHomeID = stored
            } catch (failure: Exception) {
                if (connection == asked) chosenHomeID = previous
                throw failure
            }
        }
    }

    // MARK: - Fitbit: the end

    /** A second read: a failure keeps what was known and never shows as an error of the connection. */
    private suspend fun loadRetirement(startedIn: Int) {
        if (provider != ConnectionProvider.fitbit) return
        val read = tryOrNull { repo.fitbitState() } ?: return
        if (session != startedIn) return
        fitbitListed = read.listed
        showsRemovalNotice = read.removalNotice == true
        if (!read.listed) return
        val announced = read.retirement
        if (announced == null) {
            // A server that lists Fitbit and says nothing: Google turned it off, whatever the server knows.
            if (retirement == null) retirement = FitbitRetirement.retiredByRefusal
            return
        }
        // A refusal says more than an announcement that has not caught up.
        if (retirement == FitbitRetirement.retiredByRefusal && !announced.ended) return
        retirement = announced
    }

    /** Whether it can no longer be connected. Always for Fitbit, whatever the server says. */
    val isRetired: Boolean
        get() = provider == ConnectionProvider.fitbit || retirement?.ended == true

    /** Fitbit only while the server still lists it or the account is still connected. */
    val isOffered: Boolean
        get() {
            if (provider != ConnectionProvider.fitbit) return true
            if (retirement?.offered == false) return false
            return fitbitListed == true || status?.connected == true
        }

    /** Gone at once. When the server does not hear of it, the next read brings the note back. */
    suspend fun dismissRemovalNotice() {
        if (!showsRemovalNotice) return
        showsRemovalNotice = false
        tryOrNull { repo.dismissFitbitRemovalNotice() }
    }

    /** `true` when the refusal only says that the service is gone. That is a state, no error. */
    private fun absorbRetirement(error: Throwable): Boolean {
        if (provider != ConnectionProvider.fitbit || !FitbitRetirement.isRetiredRefusal(error)) return false
        if (retirement?.ended != true) retirement = FitbitRetirement.retiredByRefusal
        return true
    }

    // MARK: - Sign-out

    override fun clearOnLogout() {
        session += 1
        status = null
        isWorking = false
        error = null
        forgetConnection()
        retirement = null
        fitbitListed = null
        showsRemovalNotice = false
    }
}

/** The connections of the account, one [ConnectionStore] per source. */
class ConnectionStores(api: APIClientProtocol, openSignIn: suspend (URL) -> Unit = {}) : LogoutClearable {
    private val stores: Map<ConnectionProvider, ConnectionStore> =
        ConnectionProvider.entries.associateWith { ConnectionStore(ConnectionRepository(api, it), openSignIn) }

    operator fun get(provider: ConnectionProvider): ConnectionStore = stores.getValue(provider)

    override fun clearOnLogout() = stores.values.forEach { it.clearOnLogout() }
}

// omitted: DemoNotice, intercept: the public demo refuses a connection itself; the notice before it comes with the demo
