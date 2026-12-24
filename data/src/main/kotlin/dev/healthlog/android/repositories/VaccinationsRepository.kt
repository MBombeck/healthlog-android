package dev.healthlog.android.repositories

import dev.healthlog.android.cache.CacheKey
import dev.healthlog.android.cache.SWRCoordinator
import dev.healthlog.android.models.CustomVaccineList
import dev.healthlog.android.models.EmptyPayload
import dev.healthlog.android.models.LenientListSerializer
import dev.healthlog.android.models.Vaccination
import dev.healthlog.android.models.VaccinationCreate
import dev.healthlog.android.models.VaccinationList
import dev.healthlog.android.models.VaccinationPatch
import dev.healthlog.android.services.APIClientProtocol
import dev.healthlog.android.services.APIRequest
import dev.healthlog.android.services.IdempotencyKey
import dev.healthlog.android.util.HLError
import dev.healthlog.android.util.percentEncode
import dev.healthlog.android.util.urlPathAllowed
import kotlinx.serialization.Serializable

/** The doses. Written online only: a dose needs the answer of the server for its place in the series. */
class VaccinationsRepository(private val api: APIClientProtocol, private val swr: SWRCoordinator? = null) {
    /** The newest first. [forceRevalidate] is a pull. */
    suspend fun list(forceRevalidate: Boolean = false): List<Vaccination> {
        suspend fun fetch(): VaccinationList = api.send(APIRequest.get<VaccinationList>(path))
        val swr = swr ?: return fetch().vaccinations
        return swr.fetchCachingFirst(CacheKey.Vaccinations, forceRevalidate = forceRevalidate) { fetch() }.vaccinations
    }

    suspend fun create(body: VaccinationCreate, idempotencyKey: IdempotencyKey): Vaccination {
        val created = api.send(APIRequest.post<Vaccination, _>(path, body, idempotencyKey = idempotencyKey))
        swr?.invalidate(listOf(CacheKey.Vaccinations))
        return created
    }

    suspend fun update(id: String, patch: VaccinationPatch): Vaccination {
        val updated = api.send(APIRequest.patch<Vaccination, _>(path(id), patch))
        swr?.invalidate(listOf(CacheKey.Vaccinations))
        return updated
    }

    suspend fun delete(id: String) {
        api.sendVoid(APIRequest.delete<EmptyPayload>(path(id)))
        swr?.invalidate(listOf(CacheKey.Vaccinations))
    }

    suspend fun customVaccines(): List<Vaccination.CustomVaccineRef> = api.send(APIRequest.get<CustomVaccineList>(customPath)).vaccines

    /** The address book, for "who gave it". */
    suspend fun practitioners(): List<Vaccination.Practitioner> =
        api.send(APIRequest.get<PractitionerPage>("/api/practitioners", query = listOf("limit" to practitionerLimit.toString()))).practitioners

    @Serializable(with = PractitionerPageSerializer::class)
    internal data class PractitionerPage(val practitioners: List<Vaccination.Practitioner>)

    internal object PractitionerPageSerializer :
        LenientListSerializer<Vaccination.Practitioner, PractitionerPage>("PractitionerPage", Vaccination.Practitioner.serializer(), ::PractitionerPage)

    companion object {
        internal const val path = "/api/vaccinations"
        internal const val customPath = "/api/vaccinations/custom"
        internal const val practitionerLimit = 200

        internal fun path(id: String): String = "$path/${percentEncode(id, allowed = urlPathAllowed.replace("/", ""))}"

        /** This server has no such route, or the grant to this record does not reach it. */
        fun isRouteMissing(error: Throwable): Boolean =
            error is HLError.ModuleDisabled || error is HLError.Server && (error.status == 404 || error.status == 403)

        /** Somebody deleted the dose elsewhere. */
        fun isDoseNotFound(error: Throwable): Boolean =
            error is HLError.Server && error.status == 404 && (error.code == null || error.code == "vaccination.not-found")
    }
}
// inlined: SeriesPractitioner: an entry of the address book has the fields of `Vaccination.Practitioner`
