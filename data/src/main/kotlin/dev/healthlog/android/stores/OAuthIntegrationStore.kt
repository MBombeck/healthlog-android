package dev.healthlog.android.stores

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.healthlog.android.models.BYOCredentialsStatus
import dev.healthlog.android.models.ConnectionTestResult
import dev.healthlog.android.models.FitbitRetirement
import dev.healthlog.android.models.ManualSyncState
import dev.healthlog.android.models.OAuthIntegrationStatus
import dev.healthlog.android.repositories.OAuthIntegrationRepository
import dev.healthlog.android.util.HLError
import dev.healthlog.android.util.tryOrNull
import kotlinx.coroutines.CancellationException

/**
 * A service the account connects at the server. Swift has one core and four
 * stores that forward to it, because a view finds a store by its type; here
 * the page is given its store, so the four are the core itself.
 */
sealed class OAuthIntegrationCore(private val repo: OAuthIntegrationRepository, val provider: OAuthIntegrationRepository.Provider) : LogoutClearable {
    var status: OAuthIntegrationStatus? by mutableStateOf(null)
        private set
    var isWorking by mutableStateOf(false)
        private set
    var error: HLError? by mutableStateOf(null)
        private set
    var credentials: BYOCredentialsStatus? by mutableStateOf(null)
        private set
    var lastTestResult: ConnectionTestResult? by mutableStateOf(null)
        private set
    var syncState: ManualSyncState by mutableStateOf(ManualSyncState.Idle)
        private set
    var retirement: FitbitRetirement? by mutableStateOf(null)
        private set
    var fitbitListed: Boolean? by mutableStateOf(null)
        private set
    var showsRemovalNotice by mutableStateOf(false)
        private set

    val supportsManualSync: Boolean = provider.supportsManualSync
    val isConnected: Boolean?
        get() = status?.connected
    val supportsConnectionTest: Boolean
        get() = provider.supportsConnectionTest
    val supportsResume: Boolean
        get() = provider.resumePath != null
    val hasOwnCredentials: Boolean?
        get() = credentials?.hasCredentials

    suspend fun loadStatus() {
        error = null
        reporting({ error = it }) { status = repo.status() }
        loadRetirement()
    }

    private suspend fun loadRetirement() {
        if (provider != OAuthIntegrationRepository.Provider.fitbit) return
        val read = tryOrNull { repo.fitbitState() } ?: return
        fitbitListed = read.listed
        showsRemovalNotice = read.removalNotice == true
        if (!read.listed) return
        val announced = read.retirement
        if (announced == null) {
            if (retirement == null) retirement = FitbitRetirement.retiredByRefusal
            return
        }
        // A refusal says more than an announcement that has not caught up.
        if (retirement == FitbitRetirement.retiredByRefusal && !announced.ended) return
        retirement = announced
    }

    val isRetired: Boolean
        get() = provider == OAuthIntegrationRepository.Provider.fitbit || retirement?.ended == true
    val isOffered: Boolean
        get() {
            if (provider != OAuthIntegrationRepository.Provider.fitbit) return true
            if (retirement?.offered == false) return false
            return fitbitListed == true || status?.connected == true
        }

    suspend fun dismissRemovalNotice() {
        if (!showsRemovalNotice) return
        showsRemovalNotice = false
        tryOrNull { repo.dismissFitbitRemovalNotice() }
    }

    /** `true` when the refusal only says that the service is gone. That is a state, no error. */
    private fun absorbRetirement(error: Throwable): Boolean {
        if (provider != OAuthIntegrationRepository.Provider.fitbit || !FitbitRetirement.isRetiredRefusal(error)) return false
        if (retirement?.ended != true) retirement = FitbitRetirement.retiredByRefusal
        return true
    }

    private suspend fun working(body: suspend () -> Unit) {
        isWorking = true
        error = null
        try {
            reporting({ if (!absorbRetirement(it)) error = it }, body)
        } finally {
            isWorking = false
        }
    }

    suspend fun syncNow() {
        if (!supportsManualSync) return
        isWorking = true
        error = null
        syncState = ManualSyncState.Running
        try {
            syncState = ManualSyncState.Finished(repo.sync())
            loadStatus()
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (error: Exception) {
            if (absorbRetirement(error)) {
                syncState = ManualSyncState.Idle
                return
            }
            val state = ManualSyncState.classify(error)
            syncState = state
            if (state is ManualSyncState.Failed) this.error = error.asHLError()
            if (state == ManualSyncState.UpstreamUnavailable) loadStatus()
        } finally {
            isWorking = false
        }
    }

    suspend fun resume() {
        if (!supportsResume) return
        working {
            repo.resume()
            loadStatus()
        }
    }

    suspend fun disconnect() = working {
        repo.disconnect()
        loadStatus()
    }

    suspend fun openingExternalConnect(open: suspend () -> Unit) {
        isWorking = true
        try {
            open()
        } finally {
            isWorking = false
        }
    }

    suspend fun loadCredentialsStatus() {
        credentials = tryOrNull { repo.credentialsStatus() }
    }

    suspend fun saveCredentials(clientId: String, clientSecret: String): Boolean {
        var saved = false
        working {
            repo.saveCredentials(clientId, clientSecret)
            loadCredentialsStatus()
            loadStatus()
            saved = error == null
        }
        return saved
    }

    suspend fun deleteCredentials() = working {
        repo.deleteCredentials()
        loadCredentialsStatus()
        loadStatus()
    }

    suspend fun testConnection() {
        if (!supportsConnectionTest) return
        lastTestResult = null
        working { lastTestResult = repo.test() }
    }

    override fun clearOnLogout() {
        status = null
        isWorking = false
        error = null
        credentials = null
        lastTestResult = null
        syncState = ManualSyncState.Idle
        retirement = null
        fitbitListed = null
        showsRemovalNotice = false
    }
}

class OuraIntegrationStore(repo: OAuthIntegrationRepository) : OAuthIntegrationCore(repo, OAuthIntegrationRepository.Provider.oura)
class PolarIntegrationStore(repo: OAuthIntegrationRepository) : OAuthIntegrationCore(repo, OAuthIntegrationRepository.Provider.polar)
class FitbitIntegrationStore(repo: OAuthIntegrationRepository) : OAuthIntegrationCore(repo, OAuthIntegrationRepository.Provider.fitbit)
class StravaIntegrationStore(repo: OAuthIntegrationRepository) : OAuthIntegrationCore(repo, OAuthIntegrationRepository.Provider.strava)

// inlined: OAuthIntegrationStoreProtocol, OAuthIntegrationStoreForwarding, core: the stores are the core, see above
// omitted: DemoNotice: the demo account of iOS 1.7.3 comes with the catch-up
