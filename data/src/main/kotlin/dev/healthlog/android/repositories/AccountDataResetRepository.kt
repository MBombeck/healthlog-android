package dev.healthlog.android.repositories

import dev.healthlog.android.models.DataWipeReceipt
import dev.healthlog.android.services.APIClientProtocol
import dev.healthlog.android.services.APIRequest
import dev.healthlog.android.services.HTTPMethod
import dev.healthlog.android.util.encodeJSON
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ByteArraySerializer

/** The word the server wants to see. It is the same in every language, unlike the one the person types. */
@Serializable
data class AccountDataResetBody(val confirm: String) {
    companion object {
        const val serverConfirmToken = "DELETE"
    }
}

/** Deletes everything recorded and keeps the account. Sent once. */
class AccountDataResetRepository(private val api: APIClientProtocol) {
    suspend fun resetAllData(): DataWipeReceipt {
        val body = encodeJSON(AccountDataResetBody(AccountDataResetBody.serverConfirmToken))
        val (answer, _) = api.download(APIRequest(ByteArraySerializer(), HTTPMethod.delete, "/api/settings/data", body = body, maxRetries = 0))
        return DataWipeReceipt.parse(answer)
    }
}
