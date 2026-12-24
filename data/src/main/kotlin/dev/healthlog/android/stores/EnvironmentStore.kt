package dev.healthlog.android.stores

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.healthlog.android.models.environment.EnvironmentContextSummaryDTO
import dev.healthlog.android.models.environment.EnvironmentFetchFailureDTO
import dev.healthlog.android.models.environment.EnvironmentHomeDTO
import dev.healthlog.android.models.environment.EnvironmentOverviewDTO
import dev.healthlog.android.models.environment.EnvironmentTravelDTO
import dev.healthlog.android.repositories.EnvironmentRepository
import dev.healthlog.android.util.HLError
import kotlinx.coroutines.CancellationException

/** The home, the trips and the days of weather the server has. */
class EnvironmentStore(private val repository: EnvironmentRepository) : LogoutClearable {
    var home: EnvironmentHomeDTO? by mutableStateOf(null)
        private set
    var travel: List<EnvironmentTravelDTO> by mutableStateOf(emptyList())
        private set
    var context by mutableStateOf(EnvironmentContextSummaryDTO())
        private set

    /** Never empty, also before the first answer and when the module is off. */
    var attribution: String by mutableStateOf(EnvironmentOverviewDTO.defaultAttribution)
        private set
    var lastFetchFailure: EnvironmentFetchFailureDTO? by mutableStateOf(null)
        private set
    var isLoading by mutableStateOf(false)
        private set
    var isDisabled by mutableStateOf(false)
        private set

    /** One read has ended, either way. One that was broken off because the page was left has not. */
    var hasLoaded by mutableStateOf(false)
        private set
    var lastError: String? by mutableStateOf(null)
        private set
    private var isReloading = false

    /** A home without a place is none. */
    val hasHome: Boolean get() = home?.let { it.lat != null && it.lon != null } == true

    val hasContent: Boolean get() = hasHome || context.days > 0 || travel.isNotEmpty()

    suspend fun load() {
        if (isReloading) return
        isReloading = true
        isLoading = true
        try {
            val overview = repository.overview()
            home = overview.home
            travel = overview.travel
            context = overview.context
            lastFetchFailure = overview.lastFetchFailure
            attribution = overview.attributions.ifEmpty { listOf(overview.attribution) }.joinToString("\n")
            isDisabled = false
            lastError = null
            hasLoaded = true
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (error: Exception) {
            if (EnvironmentRepository.isEnvironmentDisabled(error)) {
                isDisabled = true
                lastError = null
            } else {
                lastError = HLError.userFacingText(error)
            }
            hasLoaded = true
        } finally {
            isLoading = false
            isReloading = false
        }
    }

    override fun clearOnLogout() {
        home = null
        travel = emptyList()
        context = EnvironmentContextSummaryDTO()
        attribution = EnvironmentOverviewDTO.defaultAttribution
        lastFetchFailure = null
        isLoading = false
        isReloading = false
        isDisabled = false
        hasLoaded = false
        lastError = null
    }
}
// inlined: handle: load
