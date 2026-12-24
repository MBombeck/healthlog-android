package dev.healthlog.android.stores

import dev.healthlog.android.cache.CacheKey
import dev.healthlog.android.models.HealthScore
import dev.healthlog.android.repositories.AnalyticsRepository
import dev.healthlog.android.services.APIRequest
import dev.healthlog.android.services.EmptyResponse
import dev.healthlog.android.util.tryOrNull
import kotlinx.serialization.Serializable

/** The note "sleep left the score", put away on the server. A second time does no harm. */
suspend fun AnalyticsRepository.dismissScoreNotice(itemKey: String) {
    api.send(APIRequest.post<EmptyResponse, ScoreNoticeDismissBody>("/api/daily/digest/dismiss", body = ScoreNoticeDismissBody(itemKey)))
}

@Serializable
private data class ScoreNoticeDismissBody(val itemKey: String)

internal fun HealthScore.withCompositionNoticeDismissed(): HealthScore =
    if (compositionNotice == null) this else copy(compositionNotice = compositionNotice.copy(dismissed = true))

/** The note goes only when the server has stored it. */
suspend fun HealthScoreStore.dismissCompositionNotice(): Boolean {
    val notice = score?.compositionNotice?.takeIf { it.isShowable } ?: return false
    if (tryOrNull { repo.dismissScoreNotice(notice.itemKey) } == null) return false
    // Another note may have come meanwhile.
    if (score?.compositionNotice?.itemKey == notice.itemKey) applyDismissedCompositionNotice()
    swr?.invalidate(listOf(CacheKey.HealthScore))
    return true
}
