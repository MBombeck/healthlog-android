package dev.healthlog.android.repositories

import dev.healthlog.android.services.APIClientProtocol
import dev.healthlog.android.services.APIRequest
import dev.healthlog.android.services.EmptyResponse
import dev.healthlog.android.services.HLLog
import dev.healthlog.android.util.HLClock
import dev.healthlog.android.util.HLError
import dev.healthlog.android.util.WireDate
import dev.healthlog.android.util.iso8601
import dev.healthlog.android.util.tryOrNull
import java.time.Instant
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/** The receipts for a consent that the server keeps, `/api/consent/ai`. */
class ConsentReceiptRepository(private val api: APIClientProtocol) {
    suspend fun hasActiveFullConsentReceipt(): Boolean {
        val full = api.send(APIRequest.get<ConsentReceiptsByKindDTO>("/api/consent/ai/latest")).aiFull ?: return false
        return full.revokedAt == null
    }

    /** [artefact] says what the person saw. The server only keeps it. */
    suspend fun mintFullConsentReceipt(artefact: String, signedAt: Instant = HLClock.now()) {
        val body = ConsentReceiptPostBody(kind = fullConsentKind, confirm = true, artefact = artefact, signedAt = iso8601(signedAt))
        api.send(APIRequest.post<ConsentReceiptMintedDTO, ConsentReceiptPostBody>("/api/consent/ai", body = body))
    }

    /** What one tap on "Accept" does on the server. With [checkExisting] a receipt that is there already is enough. */
    suspend fun recordAcceptedConsent(artefact: String, checkExisting: Boolean): AIConsentReceiptOutcome = try {
        if (checkExisting && hasActiveFullConsentReceipt()) {
            AIConsentReceiptOutcome.alreadyOnFile
        } else {
            mintFullConsentReceipt(artefact)
            HLLog.api.info("AI consent receipt recorded from the Accept tap (ai_full)")
            AIConsentReceiptOutcome.recorded
        }
    } catch (cancellation: CancellationException) {
        throw cancellation
    } catch (error: Exception) {
        if (error is HLError && isConfirmRequired(error)) {
            // No failure to show: the server wants to hear it from the person.
            HLLog.api.info("AI consent receipt refused: explicit confirmation required")
            AIConsentReceiptOutcome.needsExplicitConsent
        } else {
            HLLog.api.warning("AI consent receipt not recorded: ${(error as? HLError)?.logLabel ?: error.javaClass.simpleName}")
            AIConsentReceiptOutcome.failed
        }
    }

    /** Takes back every kind of consent. The phone has closed its own way before. */
    suspend fun revokeAll() {
        val done = tryOrNull { api.send(APIRequest.delete<EmptyResponse>("/api/consent/ai/latest")) } != null
        if (done) HLLog.api.info("AI consent receipts revoked server-side") else HLLog.api.warning("AI consent receipt revoke failed")
    }

    companion object {
        /** One yes for the assessments and for the coach. */
        const val fullConsentKind = "ai_full"
        const val confirmRequiredErrorCode = "consent.ai.confirmRequired"

        fun isConfirmRequired(error: HLError): Boolean = error is HLError.Server && error.status == 400 && error.code == confirmRequiredErrorCode
    }
}

@Serializable
data class ConsentReceiptPostBody(val kind: String, val confirm: Boolean, val artefact: String, val signedAt: String)

@Serializable
data class ConsentReceiptDTO(val id: String, val kind: String, val signedAt: WireDate, val revokedAt: WireDate? = null)

/** The newest receipt of each kind. Null: not given. */
@Serializable
data class ConsentReceiptsByKindDTO(
    @SerialName("ai_full") val aiFull: ConsentReceiptDTO? = null,
    @SerialName("ai_insights_only") val aiInsightsOnly: ConsentReceiptDTO? = null,
    @SerialName("ai_coach") val aiCoach: ConsentReceiptDTO? = null,
)

@Serializable
data class ConsentReceiptMintedDTO(val id: String, val receipt: ConsentReceiptDTO)

enum class AIConsentReceiptOutcome {
    recorded,
    alreadyOnFile,

    /** Nobody but the person's own services gets the data. */
    notNeeded,

    /** The phone could not store the consent, so there is none to give a receipt for. */
    noGrant,
    needsExplicitConsent,
    failed,
}
