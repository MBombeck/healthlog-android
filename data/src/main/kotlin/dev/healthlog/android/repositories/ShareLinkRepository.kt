package dev.healthlog.android.repositories

import dev.healthlog.android.models.CreateShareLinkBody
import dev.healthlog.android.models.EmptyPayload
import dev.healthlog.android.models.ShareLinkDTO
import dev.healthlog.android.models.ShareLinkListResponse
import dev.healthlog.android.services.APIClientProtocol
import dev.healthlog.android.services.APIRequest
import dev.healthlog.android.services.HLLog
import dev.healthlog.android.services.HTTPMethod
import dev.healthlog.android.util.HLError
import dev.healthlog.android.util.localized

/** Links for a doctor. The secret of a new one is shown once and kept nowhere. */
class ShareLinkRepository(private val api: APIClientProtocol) {
    suspend fun list(): List<ShareLinkDTO> = api.send(APIRequest.get<ShareLinkListResponse>("/api/share-links")).shareLinks

    /** After an unclear answer to [create]: one short look, nobody waits a minute for it. */
    suspend fun listAtOnce(): List<ShareLinkDTO> =
        api.send(APIRequest<ShareLinkListResponse>(HTTPMethod.get, "/api/share-links", maxRetries = 0, failFast = true)).shareLinks

    /** Never sent twice, each time would open one more way in. [elevation] proves that the person signed in again a moment ago. */
    suspend fun create(body: CreateShareLinkBody, elevation: String? = null): ShareLinkDTO {
        val request = APIRequest.post<ShareLinkDTO, CreateShareLinkBody>("/api/share-links", body = body).sentOnce().withStepUpElevation(elevation)
        val link = try {
            api.send(request)
        } catch (error: HLError) {
            throw ShareLinkError.mapped(error)
        }
        HLLog.api.info("share-link created hasToken=${link.token != null}")
        return link
    }

    /** A link that is gone already is as good. */
    suspend fun revoke(id: String) {
        try {
            api.sendVoid(APIRequest.delete<EmptyPayload>("/api/share-links/$id"))
        } catch (error: HLError.Server) {
            if (!error.refuses(404)) throw error
            HLLog.api.info("share-link revoke 404 (already gone)")
        }
    }
}

/** What the server says about the choice of a link, in words for a person. */
sealed class ShareLinkError : Exception() {
    /** It names something no link may carry. */
    data object ForbiddenLeaf : ShareLinkError() { private fun readResolve(): Any = ForbiddenLeaf }

    /** Any other word about the choice. */
    data object SelectionRejected : ShareLinkError() { private fun readResolve(): Any = SelectionRejected }

    val userFacingDescription: String
        get() = when (this) {
            ForbiddenLeaf -> localized("shareLink.error.forbiddenLeaf")
            SelectionRejected -> localized("shareLink.error.selectionRejected")
        }

    companion object {
        const val selectionCodePrefix = "share-link.selection."
        const val forbiddenLeafCode = "share-link.selection.forbidden_leaf"

        /** Any other error comes back as it is. */
        fun mapped(error: Throwable): Throwable {
            if (error !is HLError.Server || !error.refuses(422)) return error
            val tokens = listOfNotNull(error.message, error.code)
            if (tokens.none { it.startsWith(selectionCodePrefix) }) return error
            return if (forbiddenLeafCode in tokens) ForbiddenLeaf else SelectionRejected
        }
    }
}
