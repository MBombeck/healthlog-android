package dev.healthlog.android.repositories

import dev.healthlog.android.models.CoachAboutMeConflict
import dev.healthlog.android.models.CoachAboutMeDTO
import dev.healthlog.android.models.CoachAboutMeFieldChanges
import dev.healthlog.android.services.APIClientProtocol
import dev.healthlog.android.services.APIRequest
import dev.healthlog.android.util.HLError

/** `/api/coach/about-me`: what a person tells the coach about themselves. Nothing of it is kept on the phone. */
class CoachAboutMeRepository(private val api: APIClientProtocol) {
    /** `updatedAt` as last seen. This one belongs to the page alone, not to the account. */
    private var baseUpdatedAt: String? = null

    fun currentAboutMeToken(): String? = baseUpdatedAt

    /** [CoachAboutMeDTO.updatedAt] is null before the first write, and the first write then goes without a token. */
    suspend fun get(): CoachAboutMeDTO {
        val dto = api.send(APIRequest.get<CoachAboutMeDTO>(path))
        baseUpdatedAt = dto.updatedAt
        return dto
    }

    /**
     * Sends only what changed. A conflict is not sent again by itself: the token
     * moves with every field, so the old draft would overwrite what somebody
     * changed elsewhere. The fresh state comes back in [CoachAboutMeConflict].
     */
    suspend fun save(changes: CoachAboutMeFieldChanges): CoachAboutMeDTO {
        val request = APIRequest.put<CoachAboutMeDTO, _>(path, OptimisticWriteBody(payload = changes, baseUpdatedAt = baseUpdatedAt))
        try {
            val echoed = api.send(request)
            baseUpdatedAt = echoed.updatedAt
            return echoed
        } catch (error: HLError) {
            if (error.isOptimisticConflict(OptimisticConflictCode.aboutMe)) throw CoachAboutMeConflict(fresh = get())
            throw error
        }
    }

    companion object {
        const val path = "/api/coach/about-me"
    }
}

// omitted: update: `save(changes:)` took its place, nothing calls it on iOS either
// omitted: adopt, dismissQuestion, replayAdopt, replayDismiss, writeAhead, outbox, encoder: the questions of the coach, with its page
