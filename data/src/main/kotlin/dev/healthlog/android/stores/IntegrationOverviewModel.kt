package dev.healthlog.android.stores

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.healthlog.android.models.IntegrationOverview
import dev.healthlog.android.models.ServerFeatureKey
import dev.healthlog.android.models.ServerFeatureKeys
import dev.healthlog.android.repositories.IntegrationOverviewRepository
import dev.healthlog.android.services.APIClientProtocol
import dev.healthlog.android.util.tryOrNull

/** The one list of a newer server. Null: the page shows the single services instead. */
class IntegrationOverviewModel {
    var overview: IntegrationOverview? by mutableStateOf(null)
        private set

    /** Asked once, whatever came of it: until then the page shows neither. */
    var hasSettled by mutableStateOf(false)
        private set

    suspend fun load(api: APIClientProtocol, isOpen: Boolean = ServerFeatureKeys.isOpen(ServerFeatureKey.integrationsOverview)) {
        try {
            if (!isOpen) {
                overview = null
                return
            }
            tryOrNull { IntegrationOverviewRepository(api).overview() }?.let { overview = it }
        } finally {
            hasSettled = true
        }
    }
}
