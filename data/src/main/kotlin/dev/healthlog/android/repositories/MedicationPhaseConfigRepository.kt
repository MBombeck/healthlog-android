package dev.healthlog.android.repositories

import dev.healthlog.android.models.MedicationPhaseConfig
import dev.healthlog.android.models.MedicationPhaseConfigRefusal
import dev.healthlog.android.services.APIClientProtocol
import dev.healthlog.android.services.APIRequest
import dev.healthlog.android.services.IdempotencyKey
import dev.healthlog.android.util.HLError
import kotlinx.serialization.Serializable

/** When the reminders of a dose go out, for one medication. */
interface MedicationPhaseConfigProviding {
    /** The stored moments, or those of the server where none are stored. */
    suspend fun phaseConfig(medicationID: String): MedicationPhaseConfig

    /** All eight fields at once, as the route takes them. */
    suspend fun savePhaseConfig(config: MedicationPhaseConfig, medicationID: String): MedicationPhaseConfig

    /** Back to the moments of the server. */
    suspend fun resetPhaseConfig(medicationID: String)
}

class MedicationPhaseConfigRepository(private val api: APIClientProtocol) : MedicationPhaseConfigProviding {
    override suspend fun phaseConfig(medicationID: String): MedicationPhaseConfig =
        api.send(APIRequest.get<MedicationPhaseConfig>(path(medicationID)))

    override suspend fun savePhaseConfig(config: MedicationPhaseConfig, medicationID: String): MedicationPhaseConfig = try {
        api.send(APIRequest.put<MedicationPhaseConfig, _>(path(medicationID), config, idempotencyKey = IdempotencyKey()))
    } catch (error: HLError.Server) {
        // The client hands the body over as a refusal of its own; without one the bounds of the form are named.
        throw if (error.status == 422) MedicationPhaseConfigRefusal(issues = emptyList()) else error
    }

    override suspend fun resetPhaseConfig(medicationID: String) {
        api.send(APIRequest.delete<ResetAnswer>(path(medicationID), idempotencyKey = IdempotencyKey()))
    }

    @Serializable
    internal data class ResetAnswer(val reset: Boolean? = null)

    companion object {
        internal fun path(medicationID: String): String = "/api/medications/$medicationID/phase-config"
    }
}

// inlined: MedicationReminderPhase, wirePrefix, from, title, hint, Setting, minutes, valueRange, defaults, phasesOutOfRange, encode: MedicationPhaseConfig.kt in :core, with the refusal
// inlined: Issue, Mode, allowedRange, due, id, maximum, message, minimum, missed, mode, overdue, parseIssues, percent, phases, routeSuffix, stillDue, value: MedicationPhaseConfig.kt in :core, the client names the refusal
