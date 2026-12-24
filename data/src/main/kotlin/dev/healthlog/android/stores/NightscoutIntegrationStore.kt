package dev.healthlog.android.stores

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.healthlog.android.models.ConnectionTestResult
import dev.healthlog.android.models.ManualSyncState
import dev.healthlog.android.models.NightscoutStatus
import dev.healthlog.android.repositories.NightscoutRepository
import dev.healthlog.android.util.HLError
import kotlinx.coroutines.CancellationException

/** Glucose from a Nightscout of one's own. The server reads it, not the phone. */
class NightscoutIntegrationStore(private val repo: NightscoutRepository) : LogoutClearable {
    var status: NightscoutStatus? by mutableStateOf(null)
        private set
    var isWorking by mutableStateOf(false)
        private set
    var error: HLError? by mutableStateOf(null)
        private set
    var lastTestResult: ConnectionTestResult? by mutableStateOf(null)
        private set
    var syncState: ManualSyncState by mutableStateOf(ManualSyncState.Idle)
        private set

    val isConnected: Boolean?
        get() = status?.connected

    suspend fun loadStatus() {
        error = null
        reporting({ error = it }) { status = repo.status() }
    }

    private suspend fun working(body: suspend () -> Unit) {
        isWorking = true
        error = null
        try {
            reporting({ error = it }, body)
        } finally {
            isWorking = false
        }
    }

    suspend fun connect(url: String, token: String, allowPrivateHost: Boolean): Boolean {
        var connected = false
        working {
            repo.connect(url, token, allowPrivateHost)
            loadStatus()
            connected = error == null
        }
        return connected
    }

    suspend fun disconnect() = working {
        repo.disconnect()
        loadStatus()
    }

    suspend fun syncNow() {
        isWorking = true
        error = null
        syncState = ManualSyncState.Running
        try {
            syncState = ManualSyncState.Finished(repo.sync())
            loadStatus()
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (error: Exception) {
            val state = ManualSyncState.classify(error)
            syncState = state
            if (state is ManualSyncState.Failed) this.error = error.asHLError()
            if (state == ManualSyncState.UpstreamUnavailable) loadStatus()
        } finally {
            isWorking = false
        }
    }

    suspend fun testConnection() {
        lastTestResult = null
        working { lastTestResult = repo.test() }
    }

    override fun clearOnLogout() {
        status = null
        isWorking = false
        error = null
        lastTestResult = null
        syncState = ManualSyncState.Idle
    }
}
