package dev.healthlog.android.stores

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.healthlog.android.models.TreatmentSeriesCapability
import dev.healthlog.android.models.TreatmentSeriesDTO
import dev.healthlog.android.repositories.TreatmentSeriesRepository
import dev.healthlog.android.util.LoadFreshness
import kotlinx.coroutines.CancellationException

/** The series on the page for check-ups, for as long as it is open. Nothing is shown until the server gave a list. */
class TreatmentSeriesListModel(private val fetch: suspend () -> List<TreatmentSeriesDTO>) {
    constructor(repository: TreatmentSeriesRepository) : this(fetch = { repository.list() })

    sealed interface Phase {
        data object Hidden : Phase
        data class Loaded(val series: List<TreatmentSeriesDTO>) : Phase
    }

    var phase: Phase by mutableStateOf(Phase.Hidden)
        private set

    /** True when the server answered, whatever it said. */
    suspend fun load(): Boolean = try {
        phase = Phase.Loaded(fetch())
        true
    } catch (cancellation: CancellationException) {
        throw cancellation
    } catch (error: Exception) {
        phase = phase(after = error, holding = phase)
        LoadFreshness.arrived(despite = error)
    }

    companion object {
        /** A server without series takes them away. Anything else keeps what is there. */
        fun phase(after: Throwable, holding: Phase): Phase =
            if (TreatmentSeriesCapability.Probe.of(after) == TreatmentSeriesCapability.Probe.absent) Phase.Hidden else holding
    }
}
