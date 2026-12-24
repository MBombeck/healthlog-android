package dev.healthlog.android.stores

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.healthlog.android.models.WithingsStatus
import dev.healthlog.android.repositories.WithingsRepository
import dev.healthlog.android.util.HLError

class WithingsIntegrationStore(private val repo: WithingsRepository) : LogoutClearable {
    var status: WithingsStatus? by mutableStateOf(null)
        private set
    var isWorking by mutableStateOf(false)
        private set
    var error: HLError? by mutableStateOf(null)
        private set

    suspend fun loadStatus() {
        error = null
        reporting({ error = it }) { status = repo.status() }
    }

    private suspend fun working(body: suspend () -> Unit) {
        isWorking = true
        error = null
        try {
            reporting({ error = it }) {
                body()
                loadStatus()
            }
        } finally {
            isWorking = false
        }
    }

    suspend fun syncNow() = working { repo.sync() }
    suspend fun resume() = working { repo.resume() }
    suspend fun disconnect() = working { repo.disconnect() }

    suspend fun openingExternalConnect(open: suspend () -> Unit) {
        isWorking = true
        try {
            open()
        } finally {
            isWorking = false
        }
    }

    override fun clearOnLogout() {
        status = null
        isWorking = false
        error = null
    }
}
