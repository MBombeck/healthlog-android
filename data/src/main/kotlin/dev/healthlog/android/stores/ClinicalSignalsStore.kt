package dev.healthlog.android.stores

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.healthlog.android.models.InsightsBreathingScreeningDTO
import dev.healthlog.android.models.InsightsHealthStatusDTO
import dev.healthlog.android.models.InsightsLabsChangesDTO
import dev.healthlog.android.repositories.ClinicalSignalsRepository
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope

/** The three hints beside the pages, each on its own. */
class ClinicalSignalsStore(private val repo: ClinicalSignalsRepository) : LogoutClearable {
    var healthStatus: InsightsHealthStatusDTO? by mutableStateOf(null)
        private set
    var breathing: InsightsBreathingScreeningDTO? by mutableStateOf(null)
        private set
    var labsChanges: InsightsLabsChangesDTO? by mutableStateOf(null)
        private set
    var isLoading by mutableStateOf(false)
        private set
    var hasSettledOnce by mutableStateOf(false)
        private set

    suspend fun load() {
        isLoading = true
        try {
            coroutineScope {
                val status = async { repo.fetchHealthStatus() }
                val breath = async { repo.fetchBreathingScreening() }
                val labs = async { repo.fetchLabsChanges() }
                healthStatus = status.await()
                breathing = breath.await()
                labsChanges = labs.await()
            }
        } finally {
            isLoading = false
            hasSettledOnce = true
        }
    }

    suspend fun refresh() = load()

    override fun clearOnLogout() {
        healthStatus = null
        breathing = null
        labsChanges = null
        isLoading = false
        hasSettledOnce = false
    }
}
