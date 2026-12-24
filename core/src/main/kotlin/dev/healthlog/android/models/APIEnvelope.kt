package dev.healthlog.android.models

import dev.healthlog.android.models.labs.LabsRefusal
import dev.healthlog.android.services.AnyJSONSerializer
import dev.healthlog.android.util.HLError
import dev.healthlog.android.util.HandWrittenCodable
import dev.healthlog.android.util.KeyedDecodingContainer
import dev.healthlog.android.util.tryOrNull
import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable

/** `{ data, error, errorCode?, meta? }`, the frame around every answer of the server. */
data class APIEnvelope<T : Any>(
    val data: T?,
    val error: String?,
    val errorCode: String? = null,
    val meta: APIEnvelopeMeta? = null,
) {
    class Serializer<T : Any>(private val payload: KSerializer<T>) : HandWrittenCodable<APIEnvelope<T>>("APIEnvelope") {
        override fun init(c: KeyedDecodingContainer) = APIEnvelope(
            data = c.decodeIfPresent("data", payload),
            error = decodeErrorText(c),
            errorCode = c.decodeIfPresent<String>("errorCode"),
            meta = c.decodeIfPresent<APIEnvelopeMeta>("meta"),
        )

        /** The idempotency wrapper alone sends an object here. */
        @Serializable
        private data class ObjectError(val message: String? = null)

        /** Never throws: an unreadable `error` must not take the data and the code with it. */
        private fun decodeErrorText(c: KeyedDecodingContainer): String? {
            tryOrNull { c.decodeIfPresent<String>("error") }?.let { return it }
            return tryOrNull { c.decodeIfPresent("error", ObjectError.serializer()) }?.message
        }
    }
}

@Serializable(with = APIEnvelopeMeta.Serializer::class)
data class APIEnvelopeMeta(
    val errorCode: String? = null,
    val module: String? = null,
    /** The password was right, a second factor is still missing. */
    val mfaRequired: Boolean? = null,
    /** Single-use, about five minutes. Sensitive: never logged. */
    val mfaTicket: String? = null,
    val methods: List<String>? = null,
    /** Why, where "not acceptable" is not enough to tell a person. */
    val reason: String? = null,
    val capability: String? = null,
    val unknownLeaves: List<String>? = null,
    val upstreamStatus: Int? = null,
    val smtpCode: Int? = null,
    val upstreamBody: String? = null,
    val alias: String? = null,
    val mergedInto: String? = null,
    /** ISO 8601, when a locked account is erased. */
    val purgeAt: String? = null,
    val existingId: String? = null,
    /** The unit that was refused, for the further units of a marker. */
    val unit: String? = null,
) {
    internal object Serializer : HandWrittenCodable<APIEnvelopeMeta>("APIEnvelopeMeta") {
        override fun init(c: KeyedDecodingContainer) = APIEnvelopeMeta(
            errorCode = c.decodeIfPresent<String>("errorCode"),
            module = c.decodeIfPresent<String>("module"),
            mfaRequired = c.decodeIfPresent<Boolean>("mfaRequired"),
            mfaTicket = c.decodeIfPresent<String>("mfaTicket"),
            methods = c.decodeIfPresent<List<String>>("methods"),
            reason = tryOrNull { c.decodeIfPresent<String>("reason") },
            capability = tryOrNull { c.decodeIfPresent<String>("capability") },
            // A detail that cannot be read is absent. It never costs the code beside it.
            unknownLeaves = tryOrNull { c.decodeIfPresent<List<String>>("unknownLeaves") },
            upstreamStatus = tryOrNull { c.decodeIfPresent<Int>("upstreamStatus") },
            smtpCode = tryOrNull { c.decodeIfPresent<Int>("smtpCode") },
            upstreamBody = tryOrNull { c.decodeIfPresent<String>("upstreamBody") },
            alias = tryOrNull { c.decodeIfPresent<String>("alias") },
            mergedInto = tryOrNull { c.decodeIfPresent<String>("mergedInto") },
            purgeAt = tryOrNull { c.decodeIfPresent<String>("purgeAt") },
            existingId = tryOrNull { c.decodeIfPresent<String>("existingId") },
            unit = tryOrNull { c.decodeIfPresent<String>("unit") },
        )
    }
}

/** Which refusals carry a reason worth a sentence of its own. */
object APIRefusal {
    val reasonedCodes: Set<String> = setOf(
        HealthScoreConfigErrorCode.tooNarrow, LabsRefusal.unitMismatch, LabsRefusal.aliasTaken, LabsRefusal.markerNotFound,
        LabsRefusal.unitsSameAsMarker, LabsRefusal.unitsDuplicate,
    )

    const val mfaEnrollmentRequiredCode = "auth.mfa.enrollment_required"

    /** Throws only with a known code and a detail beside it; otherwise the general path goes on. */
    fun throwIfReasoned(meta: APIEnvelopeMeta?) {
        if (meta?.errorCode == AccountDeletionWire.deletionPendingCode) {
            throw HLError.AccountDeletionPending(purgeAt = AccountDeletionWire.date(meta.purgeAt))
        }
        if (meta?.errorCode == mfaEnrollmentRequiredCode) throw HLError.MfaEnrollmentRequired
        val code = meta?.errorCode?.takeIf { it in reasonedCodes } ?: return
        val detail = when (code) {
            LabsRefusal.aliasTaken -> meta.alias
            LabsRefusal.markerNotFound -> meta.mergedInto
            LabsRefusal.unitsSameAsMarker, LabsRefusal.unitsDuplicate -> meta.unit
            else -> meta.reason
        }
        if (detail.isNullOrEmpty()) return
        throw HLError.RefusedWithReason(code, detail)
    }
}

/** For an envelope without a payload. */
@Serializable(with = EmptyPayloadSerializer::class)
class EmptyPayload

internal object EmptyPayloadSerializer : AnyJSONSerializer<EmptyPayload>("EmptyPayload", ::EmptyPayload)
