package dev.healthlog.android.repositories

import dev.healthlog.android.cache.CacheKey
import dev.healthlog.android.cache.SWRCoordinator
import dev.healthlog.android.models.CustomVaccineList
import dev.healthlog.android.models.CustomVaccineWrite
import dev.healthlog.android.models.EmptyPayload
import dev.healthlog.android.models.Vaccination
import dev.healthlog.android.models.VaccinationBoosterPlan
import dev.healthlog.android.models.VaccinationCreate
import dev.healthlog.android.models.VaccinationDetail
import dev.healthlog.android.models.VaccinationList
import dev.healthlog.android.models.VaccinationPatch
import dev.healthlog.android.models.VaccinationsListLayout
import dev.healthlog.android.models.VaccinationsListLayoutPut
import dev.healthlog.android.services.APIClientProtocol
import dev.healthlog.android.services.APIRequest
import dev.healthlog.android.services.IdempotencyKey
import dev.healthlog.android.util.HLError

/** The doses. Written online only: a dose needs the answer of the server for its place in the series. */
class VaccinationsRepository(private val api: APIClientProtocol, private val swr: SWRCoordinator? = null) {
    /** The newest first. [forceRevalidate] is a pull. */
    suspend fun list(forceRevalidate: Boolean = false): VaccinationList {
        suspend fun fetch(): VaccinationList = api.send(APIRequest.get<VaccinationList>(path))
        val swr = swr ?: return fetch()
        return swr.fetchCachingFirst(CacheKey.Vaccinations, forceRevalidate = forceRevalidate) { fetch() }
    }

    suspend fun layout(forceRevalidate: Boolean = false): VaccinationsListLayout {
        suspend fun fetch(): VaccinationsListLayout = api.send(APIRequest.get<VaccinationsListLayout>(layoutPath))
        val swr = swr ?: return fetch()
        return swr.fetchCachingFirst(CacheKey.VaccinationsLayout, forceRevalidate = forceRevalidate) { fetch() }
    }

    suspend fun saveLayout(isByVaccine: Boolean): VaccinationsListLayout =
        api.send(APIRequest.put<VaccinationsListLayout, _>(layoutPath, VaccinationsListLayoutPut(isByVaccine))).also { swr?.writeThrough(CacheKey.VaccinationsLayout, it) }

    /** One dose with its documents; the list leaves those out. */
    suspend fun detail(id: String): VaccinationDetail = api.send(APIRequest.get<VaccinationDetail>(path(id)))

    suspend fun create(body: VaccinationCreate, idempotencyKey: IdempotencyKey): Vaccination {
        val created = api.send(APIRequest.post<Vaccination, _>(path, body, idempotencyKey = idempotencyKey))
        swr?.invalidate(dependentKeys)
        return created
    }

    suspend fun update(id: String, patch: VaccinationPatch): VaccinationDetail {
        val updated = api.send(APIRequest.patch<VaccinationDetail, _>(path(id), patch))
        swr?.invalidate(dependentKeys)
        return updated
    }

    suspend fun delete(id: String) {
        api.sendVoid(APIRequest.delete<EmptyPayload>(path(id)))
        swr?.dropEntries(listOf(id), from = dependentKeys)
    }

    /** Brings a deleted dose back with its documents. Restoring one that is there changes nothing. */
    suspend fun restore(id: String): VaccinationDetail {
        val restored = api.send(APIRequest.post<VaccinationDetail, _>("${path(id)}/restore", EmptyPayload(), idempotencyKey = IdempotencyKey()))
        swr?.invalidate(dependentKeys)
        return restored
    }

    /** Plans the reminder of a booster. The server keeps one for each antigen, so a second plan moves it and never makes another. */
    suspend fun planBooster(id: String, plan: VaccinationBoosterPlan) {
        api.sendVoid(APIRequest.post<EmptyPayload, _>("${path(id)}/booster", plan, idempotencyKey = IdempotencyKey()))
        swr?.invalidate(dependentKeys)
    }

    /** The record's own vaccines; an older server has none. */
    suspend fun customVaccines(): List<Vaccination.CustomVaccineRef> = api.send(APIRequest.get<CustomVaccineList>(customPath)).vaccines

    /** Adds an own vaccine (without an [id]) or changes one. A change reaches every dose that names it, so the list is read again. */
    suspend fun saveCustomVaccine(id: String?, body: CustomVaccineWrite, idempotencyKey: IdempotencyKey): Vaccination.CustomVaccineRef {
        val request = if (id != null) {
            APIRequest.patch<Vaccination.CustomVaccineRef, _>(customPath(id), body)
        } else {
            APIRequest.post<Vaccination.CustomVaccineRef, _>(customPath, body, idempotencyKey = idempotencyKey)
        }
        return api.send(request).also { swr?.invalidate(listOf(CacheKey.Vaccinations)) }
    }

    /** Removes an own vaccine; the doses that name it keep its name. */
    suspend fun deleteCustomVaccine(id: String) {
        api.sendVoid(APIRequest.delete<EmptyPayload>(customPath(id)))
        swr?.invalidate(listOf(CacheKey.Vaccinations))
    }

    companion object {
        internal const val path = "/api/vaccinations"
        private const val layoutPath = "/api/settings/module-list-layout"
        internal const val customPath = "/api/vaccinations/custom"

        /** Every write of a dose may move the reminder of a booster on the server. */
        private val dependentKeys: List<CacheKey> = listOf(CacheKey.Vaccinations, CacheKey.MeasurementReminders)

        internal fun path(id: String): String = "$path/${VisitsRepository.escaped(id)}"

        internal fun customPath(id: String): String = "$customPath/${VisitsRepository.escaped(id)}"

        /** This server has no such route, or the grant to this record does not reach it. */
        fun isRouteMissing(error: Throwable): Boolean =
            error is HLError.ModuleDisabled || error is HLError.Server && (error.hasNoRoute || error.refuses(403))

        /** Somebody deleted the dose elsewhere. */
        fun isDoseNotFound(error: Throwable): Boolean =
            error is HLError.Server && error.refuses(404) && (error.code == null || error.code == "vaccination.not-found")
    }
}
