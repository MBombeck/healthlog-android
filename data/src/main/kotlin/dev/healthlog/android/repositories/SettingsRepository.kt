package dev.healthlog.android.repositories

import dev.healthlog.android.models.GlucoseUnit
import dev.healthlog.android.models.ProfilePatch
import dev.healthlog.android.models.ProfilePatchResult
import dev.healthlog.android.models.UserProfile
import dev.healthlog.android.services.APIClientProtocol
import dev.healthlog.android.services.APIRequest
import dev.healthlog.android.util.HandWrittenCodable
import dev.healthlog.android.util.KeyedDecodingContainer
import dev.healthlog.android.util.KeyedEncodingContainer
import dev.healthlog.android.util.tryOrNull
import kotlinx.serialization.Serializable

/** The account as the pages need it. From `DashboardRepository.swift` and `SettingsRepository+ServerPrefs.swift`. */
class SettingsRepository(internal val api: APIClientProtocol) {
    suspend fun profile(): UserProfile = api.send(APIRequest.get<UserProfile>("/api/user/profile"))

    /** A 422 that names its fields arrives as a `ProfileWriteRefusal`. */
    suspend fun patchProfile(patch: ProfilePatch): ProfilePatchResult = api.send(APIRequest.patch<ProfilePatchResult, _>("/api/user/profile", patch))

    suspend fun authMeServerPrefs(): AuthMeServerPrefs = api.send(APIRequest.get<AuthMeServerPrefs>("/api/auth/me"))

    /** Metric, British or US. Weight follows it unless the device chose a unit of its own. */
    suspend fun setUnitPreference(value: String): String =
        api.send(APIRequest.patch<UnitPreferenceDTO, _>("/api/auth/me/unit-preference", UnitPreferenceDTO(value))).unitPreference

    /** The language the server words its own texts in. It answers with the one in force; one it does not have is a 422. */
    suspend fun setAccountLanguage(code: String): String =
        api.send(APIRequest.put<AccountLanguageDTO, _>("/api/auth/me/locale", AccountLanguageDTO(locale = code))).locale

    suspend fun setGlucoseUnit(value: String): String =
        api.send(APIRequest.patch<GlucoseUnitDTO, _>("/api/auth/me/glucose-unit", GlucoseUnitDTO(value))).glucoseUnit

    suspend fun setWeekStart(value: String): String =
        api.send(APIRequest.patch<WeekStartEcho, _>("/api/user/profile", WeekStartEcho(value))).weekStart ?: value

    suspend fun setAccountTimeZone(identifier: String): String =
        api.send(APIRequest.put<AccountTimeZoneDTO, _>("/api/auth/me/timezone", AccountTimeZoneDTO(identifier))).timezone

    /** For an account without a zone only: the server keeps one that is there and answers with it. */
    suspend fun setAccountTimeZoneIfUnset(identifier: String): String =
        api.send(APIRequest.put<AccountTimeZoneDTO, _>("/api/auth/me/timezone", AccountTimeZoneIfUnset(identifier, onlyIfUnset = true))).timezone
}

/** Request and answer of `PUT /api/auth/me/locale`. */
@Serializable
data class AccountLanguageDTO(val locale: String)

@Serializable(with = GlucoseUnitDTO.Serializer::class)
data class GlucoseUnitDTO(val glucoseUnit: String) {
    internal object Serializer : HandWrittenCodable<GlucoseUnitDTO>("GlucoseUnitDTO") {
        override fun init(c: KeyedDecodingContainer) = GlucoseUnitDTO(c.decodeIfPresent<String>("glucoseUnit") ?: GlucoseUnit.mgdL.serverValue)
        override fun encode(value: GlucoseUnitDTO, c: KeyedEncodingContainer) = c.encode(value.glucoseUnit, "glucoseUnit")
    }
}

@Serializable(with = UnitPreferenceDTO.Serializer::class)
data class UnitPreferenceDTO(val unitPreference: String) {
    internal object Serializer : HandWrittenCodable<UnitPreferenceDTO>("UnitPreferenceDTO") {
        override fun init(c: KeyedDecodingContainer) = UnitPreferenceDTO(c.decodeIfPresent<String>("unitPreference") ?: "metric")
        override fun encode(value: UnitPreferenceDTO, c: KeyedEncodingContainer) = c.encode(value.unitPreference, "unitPreference")
    }
}

@Serializable(with = WeekStartEcho.Serializer::class)
data class WeekStartEcho(val weekStart: String?) {
    internal object Serializer : HandWrittenCodable<WeekStartEcho>("WeekStartEcho") {
        override fun init(c: KeyedDecodingContainer) = WeekStartEcho(tryOrNull { c.decodeIfPresent<String>("weekStart") })
        override fun encode(value: WeekStartEcho, c: KeyedEncodingContainer) = c.encodeIfPresent(value.weekStart, "weekStart")
    }
}

@Serializable
data class AccountTimeZoneDTO(val timezone: String)

@Serializable
data class AccountTimeZoneIfUnset(val timezone: String, val onlyIfUnset: Boolean)

/** What `/api/auth/me` says about units, days and the picture. Every field on its own. */
@Serializable(with = AuthMeServerPrefs.Serializer::class)
data class AuthMeServerPrefs(
    val unitPreference: String?,
    val glucoseUnit: String?,
    val glucoseUnitPresent: Boolean,
    val timezone: String?,
    val avatarUrl: String? = null,
    val weekStart: String? = null,
    val weekStartDay: Int? = null,
    /** False where [timezone] is only what the server falls back to. Null from one that would write over a zone that is there. */
    val timezoneSet: Boolean? = null,
) {
    internal object Serializer : HandWrittenCodable<AuthMeServerPrefs>("AuthMeServerPrefs") {
        override fun init(c: KeyedDecodingContainer) = AuthMeServerPrefs(
            unitPreference = tryOrNull { c.decodeIfPresent<String>("unitPreference") },
            glucoseUnit = tryOrNull { c.decodeIfPresent<String>("glucoseUnit") },
            glucoseUnitPresent = c.contains("glucoseUnit"),
            timezone = tryOrNull { c.decodeIfPresent<String>("timezone") },
            avatarUrl = tryOrNull { c.decodeIfPresent<String>("avatarUrl") },
            weekStart = tryOrNull { c.decodeIfPresent<String>("weekStart") },
            weekStartDay = tryOrNull { c.decodeIfPresent<Int>("weekStartDay") },
            timezoneSet = tryOrNull { c.decodeIfPresent<Boolean>("timezoneSet") },
        )
    }
}
