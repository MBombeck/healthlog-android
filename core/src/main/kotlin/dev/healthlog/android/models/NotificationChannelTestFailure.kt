package dev.healthlog.android.models

import dev.healthlog.android.util.RawRepresentable
import dev.healthlog.android.util.trimmingWhitespacesAndNewlines
import kotlinx.serialization.Serializable

/** Why the test of a channel did not arrive, as the server names it. */
data class NotificationChannelTestFailure(
    val reason: Reason,
    val upstreamStatus: Int? = null,
    val smtpCode: Int? = null,
    /** What the service itself answered. */
    val upstreamBody: String? = null,
) {
    constructor(detail: APIRefusalDetail) : this(
        reason = Reason.Serializer.of(detail.code),
        upstreamStatus = detail.meta.upstreamStatus,
        smtpCode = detail.meta.smtpCode,
        upstreamBody = detail.meta.upstreamBody?.trimmingWhitespacesAndNewlines()?.ifEmpty { null },
    )

    @Serializable(Reason.Serializer::class)
    enum class Reason(override val rawValue: String) : RawRepresentable {
        credentialsRejected("credentials_rejected"),
        endpointNotFound("endpoint_not_found"),
        rateLimited("rate_limited"),
        upstreamError("upstream_error"),
        upstreamRejected("upstream_rejected"),
        redirected("redirected"),
        timeout("timeout"),
        connectionFailed("connection_failed"),
        privateOriginNotApproved("private_origin_not_approved"),
        privateOriginNotGrantable("private_origin_not_grantable"),
        unknown("unknown"),
        ;

        object Serializer : TolerantServerEnum<Reason>(entries, unknownFallback = unknown, wireVocabulary = "NotificationChannelTestFailure.Reason")
    }
}
