package dev.healthlog.android.models.auth

import dev.healthlog.android.util.HandWrittenCodable
import dev.healthlog.android.util.KeyedDecodingContainer
import dev.healthlog.android.util.localized
import dev.healthlog.android.util.trimmingWhitespaces
import dev.healthlog.android.util.trimmingWhitespacesAndNewlines
import dev.healthlog.android.util.tryOrNull
import java.time.Instant
import kotlinx.serialization.Serializable

/** One signed-in browser or device. */
@Serializable(with = SessionEntrySerializer::class)
data class SessionEntry(
    val id: String,
    val device: String,
    val ipMasked: String? = null,
    val location: String? = null,
    val lastActiveAt: Instant? = null,
    val createdAt: Instant,
    val isCurrent: Boolean = false,
) {
    /** Place and masked address, whichever is there. */
    val locationLine: String?
        get() = listOfNotNull(location, ipMasked).filter { it.trimmingWhitespaces().isNotEmpty() }.ifEmpty { null }?.joinToString(", ")
    val effectiveActivityDate: Instant
        get() = lastActiveAt ?: createdAt
    val hasRecordedActivity: Boolean
        get() = lastActiveAt != null
}

internal object SessionEntrySerializer : HandWrittenCodable<SessionEntry>("SessionEntry") {
    override fun init(c: KeyedDecodingContainer) = SessionEntry(
        id = c.decode<String>("id"),
        device = c.decodeIfPresent<String>("device") ?: localized("sessions.device.unknown"),
        ipMasked = c.decodeIfPresent<String>("ipMasked"),
        location = c.decodeIfPresent<String>("location"),
        lastActiveAt = c.decodeDateIfPresent("lastActiveAt"),
        createdAt = c.decodeDate("createdAt"),
        isCurrent = c.decodeIfPresent<Boolean>("isCurrent") ?: false,
    )
}

@Serializable(with = SessionListResponseSerializer::class)
data class SessionListResponse(val sessions: List<SessionEntry>)

internal object SessionListResponseSerializer : HandWrittenCodable<SessionListResponse>("SessionListResponse") {
    override fun init(c: KeyedDecodingContainer) = SessionListResponse(c.decodeIfPresent<List<SessionEntry>>("sessions").orEmpty())
}

/** The answer to "sign out everywhere": what ended, and which shared accounts stayed. */
@Serializable(with = SessionRevokeOthersResponseSerializer::class)
data class SessionRevokeOthersResponse(
    val sessionsRevoked: Int,
    val accessTokensRevoked: Int? = null,
    val connectorsRevoked: Int? = null,
    val shareLinksRevoked: Int? = null,
    val pendingInvitesRevoked: Int? = null,
    val grantsKept: List<KeptGrant> = emptyList(),
) {
    @Serializable(with = KeptGrantSerializer::class)
    data class KeptGrant(val id: String, val username: String? = null, val displayName: String? = null, val access: String? = null) {
        val label: String?
            get() = listOf(displayName, username).firstNotNullOfOrNull { it?.trimmingWhitespacesAndNewlines()?.ifEmpty { null } }
    }
}

internal object KeptGrantSerializer : HandWrittenCodable<SessionRevokeOthersResponse.KeptGrant>("SessionRevokeOthersResponse.KeptGrant") {
    override fun init(c: KeyedDecodingContainer): SessionRevokeOthersResponse.KeptGrant {
        val account = tryOrNull { c.nestedContainer("account") }
        return SessionRevokeOthersResponse.KeptGrant(
            id = c.decode<String>("id"),
            username = tryOrNull { account?.decodeIfPresent<String>("username") },
            displayName = tryOrNull { account?.decodeIfPresent<String>("displayName") },
            access = tryOrNull { c.decodeIfPresent<String>("access") },
        )
    }
}

internal object SessionRevokeOthersResponseSerializer : HandWrittenCodable<SessionRevokeOthersResponse>("SessionRevokeOthersResponse") {
    override fun init(c: KeyedDecodingContainer) = SessionRevokeOthersResponse(
        sessionsRevoked = tryOrNull { c.decodeIfPresent<Int>("sessionsRevoked") } ?: 0,
        accessTokensRevoked = tryOrNull { c.decodeIfPresent<Int>("accessTokensRevoked") },
        connectorsRevoked = tryOrNull { c.decodeIfPresent<Int>("connectorsRevoked") },
        shareLinksRevoked = tryOrNull { c.decodeIfPresent<Int>("shareLinksRevoked") },
        pendingInvitesRevoked = tryOrNull { c.decodeIfPresent<Int>("pendingInvitesRevoked") },
        grantsKept = tryOrNull { c.decodeLossyArray<SessionRevokeOthersResponse.KeptGrant>("grantsKept") }.orEmpty(),
    )
}

// inlined: LossyGrant: decodeLossyArray
