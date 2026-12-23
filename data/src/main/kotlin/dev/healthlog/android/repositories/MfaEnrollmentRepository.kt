package dev.healthlog.android.repositories

import dev.healthlog.android.models.APIEnvelope
import dev.healthlog.android.services.APIClientProtocol
import dev.healthlog.android.services.APIRequest
import dev.healthlog.android.services.HTTPMethod
import dev.healthlog.android.services.MfaOpenPath
import dev.healthlog.android.util.HTTPURLResponse
import dev.healthlog.android.util.HandWrittenCodable
import dev.healthlog.android.util.KeyedDecodingContainer
import dev.healthlog.android.util.decodeJSON
import dev.healthlog.android.util.hlJson
import dev.healthlog.android.util.tryOrNull
import java.time.Instant
import kotlinx.serialization.Serializable

/** Whether, and by when, the account has to set up a second factor. */
sealed interface MfaEnrollmentStatus {
    data object None : MfaEnrollmentStatus

    /** The deadline is still ahead. The account works as before. */
    data class Grace(val dueAt: Instant?) : MfaEnrollmentStatus

    /** A new sign-in is refused. The session itself goes on until the server really refuses it. */
    data object Required : MfaEnrollmentStatus

    /** A word this version does not know. It is no answer and changes nothing. */
    data object Unknown : MfaEnrollmentStatus

    val isRequired: Boolean
        get() = this == Required
    val graceDueAt: Instant?
        get() = (this as? Grace)?.dueAt
}

data class MfaEnrollmentReading(
    val status: MfaEnrollmentStatus,
    /** The deadline that has passed, when the server names it. */
    val requiredSinceDueAt: Instant? = null,
    /** The routes a held session may still call. Null: the answer carried none. */
    val openPaths: List<MfaOpenPath>? = null,
)

/** The object of server 1.50 and later. Every field is read on its own, so a surprise in one costs only that one. */
@Serializable(with = AuthMeMfaEnrollment.Serializer::class)
data class AuthMeMfaEnrollment(
    val mfaEnrollment: Enrollment? = null,
    val mfaEnrollmentRequired: Boolean? = null,
    /** The server speaks of the policy in a shape this version cannot read. */
    val hasUnreadableEnrollment: Boolean = false,
) {
    @Serializable(with = Enrollment.Serializer::class)
    data class Enrollment(val state: String?, val dueAt: Instant?, val openPaths: List<MfaOpenPath>? = null) {
        internal object Serializer : HandWrittenCodable<Enrollment>("AuthMeMfaEnrollment.Enrollment") {
            override fun init(c: KeyedDecodingContainer) = Enrollment(
                state = tryOrNull { c.decodeIfPresent<String>("state") },
                dueAt = tryOrNull { c.decodeDateIfPresent("dueAt") },
                openPaths = if (!c.contains("openPaths") || c.decodeNil("openPaths")) null else tryOrNull { c.decodeLossyArray<MfaOpenPath>("openPaths") },
            )
        }
    }

    internal object Serializer : HandWrittenCodable<AuthMeMfaEnrollment>("AuthMeMfaEnrollment") {
        override fun init(c: KeyedDecodingContainer): AuthMeMfaEnrollment {
            val enrollment = tryOrNull { c.decodeIfPresent<Enrollment>("mfaEnrollment") }
            return AuthMeMfaEnrollment(
                mfaEnrollment = enrollment,
                mfaEnrollmentRequired = tryOrNull { c.decodeIfPresent<Boolean>("mfaEnrollmentRequired") },
                hasUnreadableEnrollment = enrollment == null && c.contains("mfaEnrollment") && !c.decodeNil("mfaEnrollment"),
            )
        }
    }

    /** Null when the body says nothing. */
    val status: MfaEnrollmentStatus?
        get() {
            val state = mfaEnrollment?.state
            if (state != null) {
                return when (state) {
                    "none" -> MfaEnrollmentStatus.None
                    "grace" -> MfaEnrollmentStatus.Grace(mfaEnrollment.dueAt)
                    "required" -> MfaEnrollmentStatus.Required
                    else -> null
                }
            }
            return mfaEnrollmentRequired?.let { if (it) MfaEnrollmentStatus.Required else MfaEnrollmentStatus.None }
        }

    /**
     * Null when the body says nothing: then the cookie of an older server
     * answers. A body that does speak, in words this version does not know,
     * must not fall through to it: no cookie would read as "not required".
     */
    val reading: MfaEnrollmentReading?
        get() {
            val status = status
            if (status == null) {
                if (mfaEnrollment == null && !hasUnreadableEnrollment) return null
                return MfaEnrollmentReading(MfaEnrollmentStatus.Unknown, openPaths = mfaEnrollment?.openPaths)
            }
            return MfaEnrollmentReading(
                status = status,
                requiredSinceDueAt = mfaEnrollment?.takeIf { it.state == "required" }?.dueAt,
                openPaths = mfaEnrollment?.openPaths,
            )
        }
}

/** Asks for the policy. Whatever is not answered means "not required": a guess would lock somebody out. */
class MfaEnrollmentRepository(private val api: APIClientProtocol) {
    suspend fun fetchEnrollment(): MfaEnrollmentStatus = fetchEnrollmentReading().status

    suspend fun fetchEnrollmentReading(): MfaEnrollmentReading {
        val (data, response) = api.download(APIRequest<ByteArray>(method = HTTPMethod.get, path = "/api/auth/me"))
        return projection(data)?.reading ?: MfaEnrollmentReading(enrollmentStatus(fromSetCookieOf = response))
    }

    suspend fun fetchEnrollmentRequired(): Boolean = fetchEnrollment().isRequired

    companion object {
        /** The hint of a server before 1.50, set on every read of the account. The client stores no cookies. */
        const val enrollCookieName = "hl_mfa_enroll"
        const val enrollCookiePendingValue = "required"

        internal fun projection(from: ByteArray): AuthMeMfaEnrollment? =
            tryOrNull { hlJson.decodeFromString(APIEnvelope.Serializer(AuthMeMfaEnrollment.serializer()), from.decodeToString()) }?.data
                ?: tryOrNull { decodeJSON<AuthMeMfaEnrollment>(from) }

        internal fun enrollmentStatus(fromSetCookieOf: HTTPURLResponse): MfaEnrollmentStatus {
            val header = fromSetCookieOf.value(forHTTPHeaderField = "Set-Cookie") ?: return MfaEnrollmentStatus.None
            return if (isEnrollmentPending(header)) MfaEnrollmentStatus.Required else MfaEnrollmentStatus.None
        }

        /** Name and value have to match exactly; a cleared cookie is sent empty. */
        internal fun isEnrollmentPending(setCookie: String): Boolean =
            setCookie.split(",").any { cookie ->
                val (name, value) = cookie.substringBefore(';').split("=", limit = 2).map { it.trim() }.takeIf { it.size == 2 } ?: return@any false
                name == enrollCookieName && value == enrollCookiePendingValue
            }
    }
}
