package dev.healthlog.android.models.documents

import dev.healthlog.android.models.AccountAccess
import dev.healthlog.android.models.AccountAccessEntry
import dev.healthlog.android.models.AccountAccessLevel
import dev.healthlog.android.models.AccountAccessSection
import dev.healthlog.android.models.AccountRecordKind
import dev.healthlog.android.services.HTTPMethod
import dev.healthlog.android.util.splitOmittingEmpty

/** Who may call a document route on the record of another person. */
object DocumentRouteAccess {
    enum class Need {
        /** A grant to read that covers the documents. */
        read,

        /** The guardian of a managed profile. */
        guardian,

        /** Never on the record of someone else. */
        ownerOnly,
    }

    private const val prefix = "/api/documents"
    private const val inbound = "/api/documents/inbound"
    private val guardianCollections = setOf("bulk", "capability", "deleted", "reindex")
    private val guardianActions = setOf("chat", "confirm", "extract", "facts", "index", "restore", "suggest", "summary")
    private val readActions = setOf("original", "thumbnail")

    /** Null when [path] is no document route. */
    fun need(path: String, method: HTTPMethod): Need? {
        if (path != prefix && !path.startsWith("$prefix/")) return null
        if (path.startsWith("$prefix/sources")) return Need.ownerOnly
        if (path != inbound && !path.startsWith("$inbound/")) return if (method == HTTPMethod.get) Need.read else Need.guardian
        return inboundNeed(path.removePrefix(inbound).splitOmittingEmpty('/'), method)
    }

    private fun inboundNeed(rest: List<String>, method: HTTPMethod): Need {
        val byMethod = if (method == HTTPMethod.get) Need.read else Need.guardian
        val first = rest.firstOrNull() ?: return byMethod
        when (first) {
            "source" -> return Need.ownerOnly
            "layout" -> return if (method == HTTPMethod.get) Need.read else Need.ownerOnly
            "usage" -> return Need.read
        }
        if (rest.size == 1 && first in guardianCollections) return Need.guardian
        if (rest.size < 2) return byMethod
        return when (rest[1]) {
            "purge" -> Need.ownerOnly
            in readActions -> Need.read
            in guardianActions -> Need.guardian
            else -> byMethod
        }
    }
}

val AccountAccessEntry.isGuardianOfManagedProfile: Boolean
    get() = level == AccountAccessLevel.manage && recordKind == AccountRecordKind.managed && canWrite

fun AccountAccessEntry.allowsGuardian(section: AccountAccessSection): Boolean = isGuardianOfManagedProfile && sections.contains(section)

/**
 * Whether the viewer may read and confirm what a document states: on their own
 * record, or as the guardian of a managed profile. An adult's share confirms
 * nothing at any level.
 */
val AccountAccess.reviewsDocumentFacts: Boolean
    get() = active?.allowsGuardian(section = AccountAccessSection.documents) ?: true
