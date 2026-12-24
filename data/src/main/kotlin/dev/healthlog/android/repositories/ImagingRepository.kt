package dev.healthlog.android.repositories

import dev.healthlog.android.models.EmptyPayload
import dev.healthlog.android.models.imaging.ImagingExam
import dev.healthlog.android.models.imaging.ImagingExamCreate
import dev.healthlog.android.models.imaging.ImagingExamList
import dev.healthlog.android.models.imaging.ImagingExamPatch
import dev.healthlog.android.models.imaging.ImagingRoutePaths
import dev.healthlog.android.services.APIClientProtocol
import dev.healthlog.android.services.APIRequest
import dev.healthlog.android.services.IdempotencyKey
import dev.healthlog.android.util.HLError
import dev.healthlog.android.util.percentEncode
import dev.healthlog.android.util.urlPathAllowed

/**
 * Imaging exams. Nothing waits in the outbox: the sheet keeps what was typed
 * and its key until the server has answered, so a second try writes nothing
 * twice. The files go into the vault and are linked by their id.
 */
class ImagingRepository(private val api: APIClientProtocol) {
    /** The newest first, 500 at most. */
    suspend fun list(): List<ImagingExam> = api.send(APIRequest.get<ImagingExamList>(ImagingRoutePaths.collection)).exams

    suspend fun exam(id: String): ImagingExam = api.send(APIRequest.get<ImagingExam>(path(id)))

    suspend fun create(body: ImagingExamCreate, idempotencyKey: IdempotencyKey): ImagingExam =
        api.send(APIRequest.post<ImagingExam, _>(ImagingRoutePaths.collection, body, idempotencyKey = idempotencyKey))

    suspend fun update(id: String, patch: ImagingExamPatch): ImagingExam = api.send(APIRequest.patch<ImagingExam, _>(path(id), patch))

    /** For good. The documents stay in the vault. */
    suspend fun delete(id: String) = api.sendVoid(APIRequest.delete<EmptyPayload>(path(id)))

    companion object {
        /** Deleted on another device. */
        fun isNotFound(error: Throwable): Boolean = error is HLError.Server && error.status == 404 && error.code == "imaging.notFound"

        fun isInvalid(error: Throwable): Boolean = error is HLError.Server && error.status == 422 && error.code == "imaging.invalid"

        private fun path(id: String): String = "${ImagingRoutePaths.collection}/${percentEncode(id, urlPathAllowed.replace("/", ""))}"
    }
}

// omitted: escaped: stands in `path`
