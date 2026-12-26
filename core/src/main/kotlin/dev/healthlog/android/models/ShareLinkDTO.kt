package dev.healthlog.android.models

import dev.healthlog.android.util.HandWrittenCodable
import dev.healthlog.android.util.KeyedDecodingContainer
import dev.healthlog.android.util.KeyedEncodingContainer
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException

/**
 * One link for a doctor, `/api/share-links`. The four fields with the secret
 * come only with the answer to making it, and are kept nowhere.
 */
@Serializable(with = ShareLinkDTO.Serializer::class)
data class ShareLinkDTO(
    val id: String,
    val label: String,
    val rangeStart: String,
    /** Null: the window goes along with today. */
    val rangeEnd: String?,
    val resourceTypes: List<String>,
    val allowFhirApi: Boolean,
    val expiresAt: String,
    val createdAt: String,
    val revokedAt: String?,
    val lastAccessAt: String?,
    val accessCount: Int,
    val active: Boolean,
    val protected: Boolean = false,
    val token: String?,
    val passphrase: String? = null,
    val shareUrl: String? = null,
    /** The link with the passphrase behind the `#`, for a camera. */
    val qrUrl: String? = null,
    /** The server closed it when the choice of contents was made anew. */
    val needsReselection: Boolean = false,
    /** Documents only, no values. */
    val documentOnly: Boolean = false,
) {
    /** Never the secret: the text of this value can end up in a log. */
    override fun toString(): String = "ShareLinkDTO(id=$id)"

    internal object Serializer : HandWrittenCodable<ShareLinkDTO>("ShareLinkDTO") {
        override fun init(c: KeyedDecodingContainer) = ShareLinkDTO(
            id = c.decode<String>("id"),
            label = c.decode<String>("label"),
            rangeStart = c.decode<String>("rangeStart"),
            rangeEnd = c.decodeIfPresent<String>("rangeEnd"),
            resourceTypes = c.decodeIfPresent<List<String>>("resourceTypes").orEmpty(),
            allowFhirApi = c.decodeIfPresent<Boolean>("allowFhirApi") ?: false,
            expiresAt = c.decode<String>("expiresAt"),
            createdAt = c.decode<String>("createdAt"),
            revokedAt = c.decodeIfPresent<String>("revokedAt"),
            lastAccessAt = c.decodeIfPresent<String>("lastAccessAt"),
            accessCount = c.decodeIfPresent<Int>("accessCount") ?: 0,
            active = c.decodeIfPresent<Boolean>("active") ?: true,
            protected = c.decodeIfPresent<Boolean>("protected") ?: false,
            token = c.decodeIfPresent<String>("token"),
            passphrase = c.decodeIfPresent<String>("passphrase"),
            shareUrl = c.decodeIfPresent<String>("shareUrl"),
            qrUrl = c.decodeIfPresent<String>("qrUrl"),
            needsReselection = c.decodeIfPresent<Boolean>("needsReselection") ?: false,
            documentOnly = c.decodeIfPresent<Boolean>("documentOnly") ?: false,
        )
    }
}

@Serializable
data class ShareLinkListResponse(val shareLinks: List<ShareLinkDTO>)

/** What a link may carry: everything a report may, without the insurance. */
object ShareLinkSelectionPolicy {
    val forbiddenLeaves: Set<String> = setOf("INSURANCE")

    fun offeredLeaves(from: List<String>): List<String> = from.filter { it !in forbiddenLeaves }

    /** Not empty: the server would refuse the link. */
    fun forbiddenLeaves(`in`: ReportSelection): List<String> = `in`.leaves.filter { it in forbiddenLeaves }
}

/** What makes a link. The server takes exactly these fields and refuses any other. */
@Serializable(with = CreateShareLinkBody.Serializer::class)
data class CreateShareLinkBody(
    val label: String,
    val rangeStart: String,
    /** Goes out as null for a window that goes along with today. */
    val rangeEnd: String?,
    /** Ahead of now, 90 days at most. */
    val expiresAt: String,
    val selection: ReportSelection,
    /** The visit whose open questions the link shows, fixed when it is made. Not sent at all when there is none. */
    val encounterId: String? = null,
) {
    internal object Serializer : HandWrittenCodable<CreateShareLinkBody>("CreateShareLinkBody") {
        override fun init(c: KeyedDecodingContainer): CreateShareLinkBody = throw SerializationException("CreateShareLinkBody is only written")

        override fun encode(value: CreateShareLinkBody, c: KeyedEncodingContainer) {
            c.encode(value.label, "label")
            c.encode(value.rangeStart, "rangeStart")
            if (value.rangeEnd == null) c.encodeNil("rangeEnd") else c.encode(value.rangeEnd, "rangeEnd")
            c.encode(value.expiresAt, "expiresAt")
            c.encode(value.selection, "selection")
            c.encodeIfPresent(value.encounterId, "encounterId")
        }
    }
}
