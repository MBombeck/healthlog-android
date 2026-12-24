package dev.healthlog.android.services

import dev.healthlog.android.models.EmptyPayload
import dev.healthlog.android.util.percentEncode
import dev.healthlog.android.util.urlPathAllowed
import kotlinx.serialization.Serializable

/** The phones the server knows for the account. A phone that sends its health data has a row of its own. */
@Serializable
data class DeviceRows(val devices: List<Row>) {
    @Serializable
    data class Row(val id: String, val label: String? = null, val platform: String? = null, val isCurrent: Boolean? = null)

    companion object {
        private const val path = "/api/auth/me/devices"

        suspend fun fetch(api: APIClientProtocol): DeviceRows = api.send(APIRequest.get<DeviceRows>(path))

        /** Ends what the phone sends. What it sent stays. */
        suspend fun delete(id: String, api: APIClientProtocol) {
            api.sendVoid(APIRequest.delete<EmptyPayload>("$path/${percentEncode(id, urlPathAllowed)}"))
        }

        /**
         * The row of the app that was removed from this phone. Its id is known to
         * nobody here, so it has to be the only other one with the name of this
         * phone. With two of them none is touched: a second phone of the same
         * kind would fall silent.
         */
        fun replaced(rows: List<Row>, model: String, own: String?): Row? =
            rows.filter { it.platform == "android" && it.label == model && it.id != own && it.isCurrent != true }.singleOrNull()
    }
}
