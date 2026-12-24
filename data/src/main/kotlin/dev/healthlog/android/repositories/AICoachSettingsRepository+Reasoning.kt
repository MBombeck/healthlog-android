package dev.healthlog.android.repositories

import dev.healthlog.android.models.AuthMeCoachReasoning
import dev.healthlog.android.models.CoachReasoningLevel
import dev.healthlog.android.models.CoachReasoningState
import dev.healthlog.android.services.APIClientProtocol
import dev.healthlog.android.services.APIRequest
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

/**
 * How long the coach thinks, one field of the preferences of the coach. The
 * server replaces them as a whole, so what this app does not know is read
 * and sent back untouched.
 */
class AICoachSettingsRepository(private val api: APIClientProtocol) {
    private var coachPrefsToken: String? = null

    suspend fun fetchCoachReasoning(): CoachReasoningState? = api.send(APIRequest.get<AuthMeCoachReasoning>("/api/auth/me")).coachReasoning

    suspend fun setCoachReasoning(level: CoachReasoningLevel): CoachReasoningState? {
        val apply = { prefs: JsonObject -> JsonObject(prefs + ("reasoning" to JsonPrimitive(level.rawValue))) }
        putCoachPrefs(apply(fetchCoachPrefsRaw()), reapply = apply)
        return fetchCoachReasoning()
    }

    internal suspend fun fetchCoachPrefsRaw(): JsonObject = api.send(APIRequest.get<JsonObject>(PATH)).also { coachPrefsToken = updatedAt(it) }

    internal suspend fun putCoachPrefs(raw: JsonObject, reapply: (JsonObject) -> JsonObject) {
        var body: Map<String, JsonElement> = raw
        withOptimisticConflictRetry(
            OptimisticConflictCode.coachPrefs, coachPrefsToken,
            write = { base ->
                val echoed = api.send(APIRequest.put<JsonObject, _>(PATH, OptimisticWriteBody(JsonObject(body - "updatedAt"), base)))
                coachPrefsToken = updatedAt(echoed)
            },
            reread = {
                body = reapply(fetchCoachPrefsRaw())
                coachPrefsToken
            },
        )
    }

    private fun updatedAt(raw: JsonObject): String? = (raw["updatedAt"] as? JsonPrimitive)?.takeIf { it.isString }?.contentOrNull

    private companion object {
        const val PATH = "/api/auth/me/coach-prefs"
    }
}

// inlined: fetchCoachPrefsRaw, putCoachPrefs: from AICoachSettingsRepository.swift, whose other settings come with the coach package
