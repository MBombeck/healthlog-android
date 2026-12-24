package dev.healthlog.android.repositories

import dev.healthlog.android.models.UserProfile
import dev.healthlog.android.services.APIClientProtocol
import dev.healthlog.android.services.APIRequest
import dev.healthlog.android.util.HandWrittenCodable
import dev.healthlog.android.util.KeyedDecodingContainer
import dev.healthlog.android.util.tryOrNull
import kotlinx.serialization.Serializable

/** The account as the pages need it. From `DashboardRepository.swift` and `SettingsRepository+ServerPrefs.swift`. */
class SettingsRepository(private val api: APIClientProtocol) {
    suspend fun profile(): UserProfile = api.send(APIRequest.get<UserProfile>("/api/user/profile"))

    suspend fun authMeServerPrefs(): AuthMeServerPrefs = api.send(APIRequest.get<AuthMeServerPrefs>("/api/auth/me"))

    /** The language the server words its own texts in. It answers with the one in force; one it does not have is a 422. */
    suspend fun setAccountLanguage(code: String): String =
        api.send(APIRequest.put<AccountLanguageDTO, _>("/api/auth/me/locale", AccountLanguageDTO(locale = code))).locale
}

/** Request and answer of `PUT /api/auth/me/locale`. */
@Serializable
data class AccountLanguageDTO(val locale: String)

/** What `/api/auth/me` says about units and days. Every field on its own. */
@Serializable(with = AuthMeServerPrefs.Serializer::class)
data class AuthMeServerPrefs(
    val unitPreference: String?,
    val glucoseUnit: String?,
    val glucoseUnitPresent: Boolean,
    val timezone: String?,
    val weekStart: String? = null,
    val weekStartDay: Int? = null,
) {
    internal object Serializer : HandWrittenCodable<AuthMeServerPrefs>("AuthMeServerPrefs") {
        override fun init(c: KeyedDecodingContainer) = AuthMeServerPrefs(
            unitPreference = tryOrNull { c.decodeIfPresent<String>("unitPreference") },
            glucoseUnit = tryOrNull { c.decodeIfPresent<String>("glucoseUnit") },
            glucoseUnitPresent = c.contains("glucoseUnit"),
            timezone = tryOrNull { c.decodeIfPresent<String>("timezone") },
            weekStart = tryOrNull { c.decodeIfPresent<String>("weekStart") },
            weekStartDay = tryOrNull { c.decodeIfPresent<Int>("weekStartDay") },
        )
    }
}
