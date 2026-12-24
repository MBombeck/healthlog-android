package dev.healthlog.android.repositories

import dev.healthlog.android.models.InjectionSite
import dev.healthlog.android.services.APIClientProtocol
import dev.healthlog.android.services.APIRequest
import dev.healthlog.android.util.HandWrittenCodable
import dev.healthlog.android.util.KeyedDecodingContainer
import dev.healthlog.android.util.KeyedEncodingContainer
import kotlinx.serialization.Serializable

/** The places a person never wants to use, for every medication. They win over what a medication allows. */
@Serializable(with = InjectionSitePrefsDTO.Serializer::class)
data class InjectionSitePrefsDTO(val globalExcludedInjectionSites: List<String>) {
    internal object Serializer : HandWrittenCodable<InjectionSitePrefsDTO>("InjectionSitePrefsDTO") {
        override fun init(c: KeyedDecodingContainer) =
            InjectionSitePrefsDTO(c.decodeIfPresent<List<String>>("globalExcludedInjectionSites").orEmpty())

        override fun encode(value: InjectionSitePrefsDTO, c: KeyedEncodingContainer) =
            c.encode(value.globalExcludedInjectionSites, "globalExcludedInjectionSites")
    }
}

/** An actor in Swift, without state here. */
class InjectionSitePrefsRepository(private val api: APIClientProtocol) {
    /** Without the names this app does not know. */
    suspend fun fetch(): List<InjectionSite> = sites(api.send(APIRequest.get<InjectionSitePrefsDTO>(path)))

    /** The whole list. An empty one clears it. */
    suspend fun update(excluded: List<InjectionSite>): List<InjectionSite> =
        sites(api.send(APIRequest.patch<InjectionSitePrefsDTO, _>(path, InjectionSitePrefsDTO(excluded.mapNotNull { it.serverRawValue }))))

    private fun sites(dto: InjectionSitePrefsDTO): List<InjectionSite> = dto.globalExcludedInjectionSites.mapNotNull { InjectionSite.parse(it) }

    private companion object {
        const val path = "/api/auth/me/injection-site-prefs"
    }
}
