package dev.healthlog.android.repositories

import dev.healthlog.android.models.HealthScoreConfig
import dev.healthlog.android.models.HealthScoreConfigPatchDTO
import dev.healthlog.android.models.HealthScorePillar
import dev.healthlog.android.services.APIClientProtocol
import dev.healthlog.android.services.APIRequest

/** Which pillars count. A write names the state it was made from. */
class HealthScoreConfigRepository(private val api: APIClientProtocol) {
    private var baseUpdatedAt: String? = null

    fun currentConfigToken(): String? = baseUpdatedAt

    suspend fun fetch(): HealthScoreConfig = api.send(APIRequest.get<HealthScoreConfig>(path)).also { baseUpdatedAt = it.updatedAt }

    suspend fun update(pillars: List<HealthScorePillar>): HealthScoreConfig = withOptimisticConflictRetry(
        OptimisticConflictCode.healthScoreConfig, baseUpdatedAt,
        write = { token ->
            api.send(APIRequest.patch<HealthScoreConfig, _>(path, OptimisticWriteBody(HealthScoreConfigPatchDTO.of(pillars), token)))
                .also { baseUpdatedAt = it.updatedAt }
        },
        reread = { fetch().updatedAt },
    )

    private companion object {
        const val path = "/api/auth/me/health-score-config"
    }
}

// inlined: refreshToken: `fetch`
