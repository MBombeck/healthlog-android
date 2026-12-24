package dev.healthlog.android.repositories

import dev.healthlog.android.models.AIInsightResponse
import dev.healthlog.android.models.DailyBriefingRead
import dev.healthlog.android.services.APIClientProtocol
import dev.healthlog.android.services.APIRequest
import dev.healthlog.android.util.HLError
import dev.healthlog.android.util.addingTimeInterval
import dev.healthlog.android.util.timeIntervalSince
import dev.healthlog.android.util.value
import kotlinx.coroutines.async
import kotlinx.serialization.Serializable

/** Seconds the app waits after a 429 that names no time. The route counts by the hour. */
internal const val generateCooldownWithoutRetryAfter = 60.0 * 60

/**
 * Lets the server write a briefing, which takes a while and costs something:
 * so only when somebody asked for it, one at a time, and not at all while the
 * server said that it is enough.
 */
suspend fun InsightsRepository.generateBriefing(force: Boolean = false): AIInsightResponse {
    generateHeldUntil?.let { heldUntil ->
        val remaining = heldUntil.timeIntervalSince(now())
        if (remaining > 0) throw HLError.RateLimited(retryAfter = remaining)
        generateHeldUntil = null
    }
    val joined = generateInFlight.takeIf { !force }
    if (joined != null) {
        generateJoinCount += 1
        return joined.value()
    }
    val task = tasks.async { postGenerate(api, force) }
    if (!force) generateInFlight = task
    try {
        return task.value()
    } catch (error: HLError.RateLimited) {
        val wait = error.retryAfter?.takeIf { it > 0 } ?: generateCooldownWithoutRetryAfter
        generateHeldUntil = now().addingTimeInterval(wait)
        throw error
    } finally {
        if (!force) generateInFlight = null
    }
}

/** Only reads. A stale briefing comes at once, and the server writes a new one behind it. */
suspend fun InsightsRepository.readBriefing(): DailyBriefingRead = api.send(APIRequest.get<DailyBriefingRead>("/api/insights/generate"))

@Serializable
private data class GenerateBody(val force: Boolean)

@Serializable
private data class GenerateEnvelope(val insights: AIInsightResponse, val cached: Boolean? = null)

private suspend fun postGenerate(api: APIClientProtocol, force: Boolean): AIInsightResponse =
    api.send(APIRequest.post<GenerateEnvelope, GenerateBody>("/api/insights/generate", body = GenerateBody(force), maxRetries = 0)).insights
