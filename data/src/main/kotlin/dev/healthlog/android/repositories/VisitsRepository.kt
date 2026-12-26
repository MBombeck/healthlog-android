package dev.healthlog.android.repositories

import dev.healthlog.android.cache.CacheKey
import dev.healthlog.android.cache.SWRCoordinator
import dev.healthlog.android.models.ProcedureHistory
import dev.healthlog.android.models.RelatedLink
import dev.healthlog.android.models.Visit
import dev.healthlog.android.models.VisitCreate
import dev.healthlog.android.models.VisitLinkWrite
import dev.healthlog.android.models.VisitList
import dev.healthlog.android.models.VisitPatch
import dev.healthlog.android.models.VisitQuestion
import dev.healthlog.android.models.VisitQuestionsWire
import dev.healthlog.android.models.VisitSuggestions
import dev.healthlog.android.services.APIClientProtocol
import dev.healthlog.android.services.APIRequest
import dev.healthlog.android.models.EmptyPayload
import dev.healthlog.android.services.IdempotencyKey
import dev.healthlog.android.util.HLError
import dev.healthlog.android.util.iso8601
import dev.healthlog.android.util.percentEncode
import dev.healthlog.android.util.urlPathAllowed
import java.time.Instant

/** The visits. Kept, so the page opens without a network. Written online only: a form stays open with everything typed when a save fails. */
class VisitsRepository(private val api: APIClientProtocol, private val swr: SWRCoordinator? = null) {
    /** [forceRevalidate] asks past a fresh row, but not past the stored one without a network. */
    suspend fun list(forceRevalidate: Boolean = false): VisitList {
        suspend fun fetch(): VisitList = api.send(APIRequest.get<VisitList>(path))
        return swr?.fetchCachingFirst(CacheKey.Visits, forceRevalidate = forceRevalidate) { fetch() } ?: fetch()
    }

    /** One visit with its links and every related record. */
    suspend fun detail(id: String): Visit = api.send(APIRequest.get<Visit>(path(id)))

    /** The key makes a repeated send of the same body land once. */
    suspend fun create(body: VisitCreate, idempotencyKey: IdempotencyKey): Visit =
        api.send(APIRequest.post<Visit, _>(path, body, idempotencyKey = idempotencyKey)).also { swr?.invalidate(dependentKeys) }

    suspend fun update(id: String, patch: VisitPatch): Visit =
        api.send(APIRequest.patch<Visit, _>(path(id), patch)).also { swr?.invalidate(dependentKeys) }

    /** The whole list of the questions of a visit, see [VisitQuestionsContract]. */
    suspend fun saveQuestions(id: String, questions: List<VisitQuestion>): Visit =
        api.send(APIRequest.patch<Visit, _>(path(id), VisitQuestionsWire(questions))).also { swr?.invalidate(listOf(CacheKey.Visits)) }

    /** The server keeps it for a while, see [restore]; the reminder of a booked visit goes with it. */
    suspend fun delete(id: String) {
        api.sendVoid(APIRequest.delete<EmptyPayload>(path(id)))
        swr?.dropEntries(listOf(id), from = dependentKeys)
    }

    /** Brings a deleted visit back with everything filed against it. */
    suspend fun restore(id: String): Visit =
        api.send(APIRequest.post<Visit, _>("${path(id)}/restore", EmptyPayload(), idempotencyKey = IdempotencyKey())).also { swr?.invalidate(dependentKeys) }

    /** Files records against a visit, or takes them off. The owner of the record only. */
    suspend fun link(id: String, kind: RelatedLink.Kind, ids: List<String>, isLinked: Boolean = true) {
        if (ids.isEmpty()) return
        val body = VisitLinkWrite(targetKind = kind, targetIds = ids)
        val path = "${path(id)}/links"
        api.sendVoid(if (isLinked) APIRequest.post<EmptyPayload, _>(path, body) else APIRequest.deleteWithBody<EmptyPayload, _>(path, body))
        swr?.invalidate(listOf(CacheKey.Visits))
    }

    /** The visits a record of [anchor] may belong to, by the rule of the server. */
    suspend fun suggestions(anchor: Instant): VisitSuggestions =
        api.send(APIRequest.get<VisitSuggestions>("$path/suggest", query = listOf("anchor" to iso8601(anchor))))

    /** The procedures that took place, the newest first. */
    suspend fun procedures(): List<Visit> = api.send(APIRequest.get<ProcedureHistory>("$path/procedures")).procedures

    companion object {
        const val path = "/api/encounters"

        /** The rows of one half the server sends unasked. */
        const val armLimit = 100

        /** A write may move a reminder or close a check-up on the server. */
        private val dependentKeys: List<CacheKey> = listOf(CacheKey.Visits, CacheKey.MeasurementReminders)

        internal fun path(id: String): String = "$path/${escaped(id)}"

        /** An id as one part of a path. */
        internal fun escaped(id: String): String = percentEncode(id, allowed = urlPathAllowed.replace("/", ""))

        /** 404 without a code of its own: the visit is gone. One that names the doctor or the series is a refusal of the body. */
        fun isVisitNotFound(error: Throwable): Boolean =
            error is HLError.Server && error.status == 404 && error.code?.startsWith("encounter.") != true

        /** An older server, or a record whose visits are not shared. There is nothing to show then, and nothing went wrong. */
        fun isRouteMissing(error: Throwable): Boolean =
            error is HLError.ModuleDisabled || error is HLError.Server && (error.status == 404 || error.status == 403)
    }
}
