package dev.healthlog.android.models

import dev.healthlog.android.util.HLError
import dev.healthlog.android.util.localized

/** Why a write of an answer failed, by name, because each asks something else of the person. */
sealed class AnamnesisFactFailure : Exception(null, null, false, false) {
    /** Somebody else changed the answer in the same moment. */
    data object Conflict : AnamnesisFactFailure() { private fun readResolve(): Any = Conflict }

    /** The revision is no longer the current one. */
    data object StaleRevision : AnamnesisFactFailure() { private fun readResolve(): Any = StaleRevision }
    data object InvalidValue : AnamnesisFactFailure() { private fun readResolve(): Any = InvalidValue }

    /** There is an answer already, so a first one cannot be written. */
    data object CurrentExists : AnamnesisFactFailure() { private fun readResolve(): Any = CurrentExists }

    /** The first request is still on its way. */
    data object RequestInFlight : AnamnesisFactFailure() { private fun readResolve(): Any = RequestInFlight }
    data class Other(val error: HLError) : AnamnesisFactFailure()

    object Code {
        const val conflict = "anamnesis.fact.conflict"
        const val invalidValue = "anamnesis.fact.invalidValue"
        const val currentExists = "anamnesis.fact.currentExists"
    }

    /** Whether reading the answers again is the way out. */
    val requiresReload: Boolean
        get() = when (this) {
            Conflict, StaleRevision, CurrentExists -> true
            InvalidValue, RequestInFlight, is Other -> false
        }

    val userFacingDescription: String
        get() = when (this) {
            Conflict -> localized(AnamnesisCopy.errorConflict)
            StaleRevision -> localized(AnamnesisCopy.errorStale)
            InvalidValue -> localized(AnamnesisCopy.errorInvalidValue)
            CurrentExists -> localized(AnamnesisCopy.errorCurrentExists)
            RequestInFlight -> localized(AnamnesisCopy.errorInFlight)
            is Other -> error.userFacingDescription
        }

    companion object {
        fun from(error: Exception): AnamnesisFactFailure = when (error) {
            is AnamnesisFactFailure -> error
            is HLError.IdempotencyReplayInFlight -> RequestInFlight
            is HLError.Server -> when {
                error.status == 409 && error.code == Code.conflict -> Conflict
                error.status == 409 && error.code == Code.currentExists -> CurrentExists
                // Without a code it comes from the guard against a request sent twice.
                error.status == 409 && error.code == null -> RequestInFlight
                error.status == 422 -> InvalidValue
                error.status == 404 -> StaleRevision
                else -> Other(error)
            }
            is HLError -> Other(error)
            else -> Other(HLError.Unknown(error.toString()))
        }
    }
}
// inlined: conflict, staleRevision, invalidValue, currentExists, requestInFlight, other: classes of the same name with a capital
// inlined: anamnesis_error_conflict, anamnesis_error_stale, anamnesis_error_invalidvalue, anamnesis_error_currentexists, anamnesis_error_inflight: the keys stand in AnamnesisCopy
