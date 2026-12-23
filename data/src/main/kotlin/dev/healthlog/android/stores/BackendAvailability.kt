package dev.healthlog.android.stores

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.healthlog.android.services.ReachabilityProviding
import dev.healthlog.android.util.NetworkReturn
import dev.healthlog.android.util.Task
import kotlinx.coroutines.Job

/** Whether there is a session, a network and an address. Pages ask here and nowhere else. */
class BackendAvailability(
    private val authStore: AuthStore?,
    hasServerAddress: Boolean = true,
    private val networkReturn: NetworkReturn = NetworkReturn.shared,
) {
    /** Online until told otherwise: the app never starts with "no connection". */
    var isOnline by mutableStateOf(true)
        private set
    var hasServerAddress by mutableStateOf(hasServerAddress)
    private var streamTask: Job? = null

    /** A second call takes the place of the first. */
    fun start(reachability: ReachabilityProviding) {
        streamTask?.cancel()
        streamTask = Task {
            reachability.isOnlineStream.collect { online ->
                // A return opens every failed load again, before a page sees the flag.
                networkReturn.note(online)
                isOnline = online
            }
        }
    }

    val isAuthenticated: Boolean
        get() = authStore?.phase.let { it is AuthStore.Phase.Authenticated || it is AuthStore.Phase.Authenticating }
    val isReachable: Boolean
        get() = isAuthenticated && isOnline
}

// omitted: setHasServerAddress: is the setter of hasServerAddress
