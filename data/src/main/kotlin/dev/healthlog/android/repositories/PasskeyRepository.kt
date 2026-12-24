package dev.healthlog.android.repositories

import dev.healthlog.android.models.EmptyPayload
import dev.healthlog.android.models.PasskeyEntry
import dev.healthlog.android.models.auth.PasskeyRenameBody
import dev.healthlog.android.models.auth.WebAuthnKeyName
import dev.healthlog.android.services.APIClientProtocol
import dev.healthlog.android.services.APIRequest

/** The passkeys of the account. They are made and used in the browser; the list is the same. */
class PasskeyRepository(private val api: APIClientProtocol) {
    suspend fun list(): List<PasskeyEntry> = api.send(APIRequest.get<List<PasskeyEntry>>("/api/auth/passkeys"))

    suspend fun delete(id: String) = api.sendVoid(APIRequest.delete<EmptyPayload>("/api/auth/passkeys/$id"))

    suspend fun rename(id: String, name: String) =
        api.sendVoid(APIRequest.patch<EmptyPayload, _>("/api/auth/passkeys/$id", PasskeyRenameBody(WebAuthnKeyName.normalized(name))))
}
