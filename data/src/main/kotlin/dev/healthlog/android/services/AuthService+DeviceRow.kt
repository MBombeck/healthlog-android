package dev.healthlog.android.services

import dev.healthlog.android.models.EmptyPayload
import dev.healthlog.android.util.percentEncode
import dev.healthlog.android.util.urlPathAllowed
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.Serializable

/** Takes this device off the server's list while the session still counts, so no push arrives after the sign-out. Tried once. */
internal suspend fun AuthService.deleteOwnDeviceRow() {
    val list = APIRequest<OwnDeviceList>(
        method = HTTPMethod.get, path = "/api/auth/me/devices", maxRetries = 0, failFast = true, allowsAuthenticationRecovery = false,
    )
    try {
        val current = api.send(list).devices.firstOrNull { it.isCurrent == true }
        if (current == null) {
            HLLog.auth.info("Logout: no current device row to delete")
            return
        }
        val delete = APIRequest<EmptyPayload>(
            method = HTTPMethod.delete,
            path = "/api/auth/me/devices/${percentEncode(current.id, urlPathAllowed)}",
            maxRetries = 0,
            failFast = true,
            allowsAuthenticationRecovery = false,
        )
        api.sendVoid(delete)
        HLLog.auth.info("Logout: device row deleted")
    } catch (cancellation: CancellationException) {
        throw cancellation
    } catch (error: Exception) {
        HLLog.auth.warning("Logout: device row not deleted err=${error.javaClass.simpleName}")
    }
}

@Serializable
internal data class OwnDeviceList(val devices: List<Device>) {
    @Serializable
    data class Device(val id: String, val isCurrent: Boolean? = null)
}
