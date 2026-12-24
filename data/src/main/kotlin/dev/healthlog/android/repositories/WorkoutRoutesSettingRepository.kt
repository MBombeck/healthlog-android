package dev.healthlog.android.repositories

import dev.healthlog.android.models.WorkoutIngestDTO
import dev.healthlog.android.models.withRoute
import dev.healthlog.android.services.APIClientProtocol
import dev.healthlog.android.services.APIRequest
import dev.healthlog.android.util.KnownServerVersion
import dev.healthlog.android.util.UserDefaults
import dev.healthlog.android.util.trimmingWhitespacesAndNewlines
import kotlinx.serialization.Serializable

/** Body and answer of `/api/auth/me/workout-routes`. */
@Serializable
data class WorkoutRoutesSettingDTO(val storeWorkoutRoutes: Boolean)

interface WorkoutRoutesSettingServing {
    suspend fun fetch(): WorkoutRoutesSettingDTO
    suspend fun update(storeWorkoutRoutes: Boolean): WorkoutRoutesSettingDTO
}

/** Whether the server keeps tracks. Off until somebody switches it on; off again, the stored ones stay with their workout. */
class WorkoutRoutesSettingRepository(private val api: APIClientProtocol) : WorkoutRoutesSettingServing {
    override suspend fun fetch(): WorkoutRoutesSettingDTO = api.send(APIRequest.get<WorkoutRoutesSettingDTO>(path))

    override suspend fun update(storeWorkoutRoutes: Boolean): WorkoutRoutesSettingDTO =
        api.send(APIRequest.patch<WorkoutRoutesSettingDTO, _>(path, WorkoutRoutesSettingDTO(storeWorkoutRoutes)))

    companion object {
        const val path = "/api/auth/me/workout-routes"
    }
}

/**
 * The side of the phone, and the one gate every track passes. A track says
 * where somebody was. It leaves the phone only when the server is known to take
 * it and this person switched the sending on in this app, which is also when
 * the phone asked them. Switched on in the web alone, nothing is read here.
 */
object WorkoutRouteOptIn {
    const val minimumServerVersion = "1.44.0"

    fun key(ownerUserID: String?): String = "hl.workoutRoutes.optIn." + partitionToken(ownerUserID)

    fun isOn(ownerUserID: String?, defaults: UserDefaults = UserDefaults.standard): Boolean = defaults.bool(forKey = key(ownerUserID))

    fun set(on: Boolean, ownerUserID: String?, defaults: UserDefaults = UserDefaults.standard) =
        if (on) defaults.set(true, forKey = key(ownerUserID)) else defaults.removeObject(forKey = key(ownerUserID))

    fun serverSupportsRoutes(defaults: UserDefaults = UserDefaults.standard): Boolean =
        KnownServerVersion.isAtLeast(minimumServerVersion, defaults = defaults)

    /** Never for nobody. */
    fun allowsUpload(ownerUserID: String?, defaults: UserDefaults = UserDefaults.standard): Boolean {
        val owner = ownerUserID?.trimmingWhitespacesAndNewlines()
        if (owner.isNullOrEmpty()) return false
        return serverSupportsRoutes(defaults) && isOn(owner, defaults)
    }

    data class Gated(val workouts: List<WorkoutIngestDTO>, val stripped: Boolean)

    /** Asked for every request, the one from the outbox included. */
    fun enforce(workouts: List<WorkoutIngestDTO>, allowed: Boolean): Gated {
        if (allowed || workouts.none { it.route != null }) return Gated(workouts, stripped = false)
        return Gated(workouts.map { if (it.route == null) it else it.withRoute(null) }, stripped = true)
    }

    /** The id of the account as part of a key: only letters, digits, `_` and `-`, at most 64. */
    private fun partitionToken(ownerUserID: String?): String =
        ownerUserID?.trimmingWhitespacesAndNewlines().orEmpty()
            .filter { it in '0'..'9' || it in 'A'..'Z' || it in 'a'..'z' || it == '_' || it == '-' }
            .take(64).ifEmpty { "_anonymous" }
}
