package dev.healthlog.android.repositories

import dev.healthlog.android.models.records.EmergencyProfile
import dev.healthlog.android.models.records.EmergencyProfilePatch
import dev.healthlog.android.services.APIClientProtocol
import dev.healthlog.android.services.APIRequest
import dev.healthlog.android.util.HLError

/**
 * The emergency profile. No outbox, like the other answers of "About me": an
 * edit is a deliberate act on an open sheet, and a failure stays on that sheet.
 * The routes serve the person's own record and the guardian of a managed
 * profile; everyone else gets a 403, see [isUnavailable].
 */
class EmergencyProfileRepository(private val api: APIClientProtocol) {
    suspend fun profile(): EmergencyProfile = api.send(APIRequest.get<EmergencyProfile>(path))

    /** Writes the changed fields and returns the profile as it now stands. */
    suspend fun update(patch: EmergencyProfilePatch): EmergencyProfile = api.send(APIRequest.patch<EmergencyProfile, _>(path, patch))

    companion object {
        const val path = "/api/anamnesis/emergency"

        /** Not there for this person: a server without the route, or somebody else's record. The page then shows no card at all. */
        fun isUnavailable(error: Throwable): Boolean = error is HLError.Server && (error.status == 403 || error.status == 404)
    }
}
