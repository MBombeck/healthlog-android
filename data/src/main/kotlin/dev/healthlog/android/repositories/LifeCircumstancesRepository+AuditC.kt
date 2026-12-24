package dev.healthlog.android.repositories

import dev.healthlog.android.models.lifecircumstances.AuditCResult
import dev.healthlog.android.models.seizures.SeizureDateFormat
import dev.healthlog.android.services.APIRequest
import dev.healthlog.android.services.EmptyResponse
import dev.healthlog.android.util.percentEncode
import dev.healthlog.android.util.urlPathAllowed
import java.time.Instant
import kotlinx.serialization.Serializable

/** Sends the answers. The server scores them. */
suspend fun LifeCircumstancesRepository.submitAuditC(submission: AuditCSubmission): AuditCResult =
    api.send(APIRequest.post<AuditCResultEnvelope, _>(LifeCircumstancesRepository.auditCPath, AuditCBody(submission))).result

suspend fun LifeCircumstancesRepository.removeAuditC(id: String) {
    api.send(APIRequest.delete<EmptyResponse>("${LifeCircumstancesRepository.auditCPath}/${percentEncode(id, allowed = urlPathAllowed.replace("/", ""))}"))
}

/** The answers of one try. A second try sends the very same, so there is one entry. */
data class AuditCSubmission(
    /** The points of each answer, in the order of the questions. */
    val items: List<Int>,
    val takenAt: Instant,
    val timeZone: String,
    /** The language of the wording, as the server sent it. */
    val locale: String,
    val externalId: String,
)

@Serializable
internal data class AuditCBody(val items: List<Int>, val takenAt: String, val tz: String, val locale: String, val source: String, val externalId: String) {
    companion object {
        operator fun invoke(submission: AuditCSubmission) = AuditCBody(
            items = submission.items,
            takenAt = SeizureDateFormat.wire(submission.takenAt),
            tz = submission.timeZone,
            locale = submission.locale,
            // The server knows the web and the app, and the app by this word.
            source = "IOS",
            externalId = submission.externalId,
        )
    }
}

@Serializable
internal data class AuditCResultEnvelope(val result: AuditCResult)
// inlined: /api/anamnesis/audit-c: LifeCircumstancesRepository.auditCPath
