package dev.healthlog.android.services

import dev.healthlog.android.util.HandWrittenCodable
import dev.healthlog.android.util.KeyedDecodingContainer
import dev.healthlog.android.util.tryOrNull
import kotlinx.serialization.Serializable

/** Whether the server takes new accounts, and whether the first one needs the setup token from its log. */
@Serializable(with = RegistrationStatus.Serializer::class)
data class RegistrationStatus(val registrationEnabled: Boolean, val setupRequired: Boolean = false) {
    internal object Serializer : HandWrittenCodable<RegistrationStatus>("RegistrationStatus") {
        override fun init(c: KeyedDecodingContainer) = RegistrationStatus(
            registrationEnabled = c.decode<Boolean>("registrationEnabled"),
            setupRequired = tryOrNull { c.decodeIfPresent<Boolean>("setupRequired") } ?: false,
        )
    }

    companion object {
        /** The question was not answered: assumed open. */
        val unknown = RegistrationStatus(registrationEnabled = true)
    }
}

@Serializable
internal data class RegisterRequestBody(
    val email: String,
    val username: String,
    val password: String,
    val timezone: String,
    val inviteToken: String? = null,
    val setupToken: String? = null,
)

suspend fun AuthService.registrationStatus(): RegistrationStatus = tryOrNull {
    api.send(
        APIRequest<RegistrationStatus>(method = HTTPMethod.get, path = "/api/auth/registration-status", maxRetries = 0, failFast = true),
    )
} ?: RegistrationStatus.unknown
