package dev.healthlog.android.repositories

import dev.healthlog.android.models.AuthMeCoachReasoning
import dev.healthlog.android.models.CoachReasoningLevel
import dev.healthlog.android.models.CoachReasoningState
import dev.healthlog.android.models.DisableCoachDTO
import dev.healthlog.android.models.DisableCoachWrite
import dev.healthlog.android.models.DocumentsAutoAiReadDTO
import dev.healthlog.android.models.DocumentsAutoAiReadWrite
import dev.healthlog.android.models.InsightsPrivacyMode
import dev.healthlog.android.models.InsightsPrivacyModeWrite
import dev.healthlog.android.models.InsightsPrivacySettingsDTO
import dev.healthlog.android.services.APIClientProtocol
import dev.healthlog.android.services.APIRequest
import dev.healthlog.android.services.EmptyResponse
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

/** The switches of the coach and of the insights that belong to the account. */
class AICoachSettingsRepository(private val api: APIClientProtocol) {
    /** `updatedAt` as last seen. Null before the first save, which then goes without a token. */
    @Volatile
    private var coachPrefsToken: String? = null

    fun currentCoachPrefsToken(): String? = coachPrefsToken

    // MARK: - documentsAutoAiRead

    suspend fun fetchDocumentsAutoAiRead(): Boolean =
        api.send(APIRequest.get<DocumentsAutoAiReadDTO>("/api/auth/me/documents-auto-ai-read")).documentsAutoAiRead

    /** Answers what the server made of it. */
    suspend fun setDocumentsAutoAiRead(enabled: Boolean): Boolean = api.send(
        APIRequest.patch<DocumentsAutoAiReadDTO, DocumentsAutoAiReadWrite>("/api/auth/me/documents-auto-ai-read", body = DocumentsAutoAiReadWrite(enabled)),
    ).documentsAutoAiRead

    // MARK: - insightsPrivacyMode

    suspend fun fetchInsightsPrivacyMode(): InsightsPrivacyMode =
        api.send(APIRequest.get<InsightsPrivacySettingsDTO>("/api/insights/settings")).privacyMode

    suspend fun setInsightsPrivacyMode(mode: InsightsPrivacyMode) {
        api.send(APIRequest.put<EmptyResponse, InsightsPrivacyModeWrite>("/api/insights/settings", body = InsightsPrivacyModeWrite(mode)))
    }

    // MARK: - disableCoach

    suspend fun fetchDisableCoach(): Boolean = api.send(APIRequest.get<DisableCoachDTO>("/api/auth/me/disable-coach")).disableCoach

    /** Only ever after a tap of the person: what this phone thinks by itself must not switch the coach off everywhere. */
    suspend fun setDisableCoach(disabled: Boolean): Boolean =
        api.send(APIRequest.patch<DisableCoachDTO, DisableCoachWrite>("/api/auth/me/disable-coach", body = DisableCoachWrite(disabled))).disableCoach

    // MARK: - coach-prefs

    /** As it came. The PUT replaces all of it, so a field this app does not know has to go back untouched, and a missing one has to stay missing. */
    suspend fun fetchCoachPrefsRaw(): JsonObject =
        api.send(APIRequest.get<JsonObject>("/api/auth/me/coach-prefs")).also { coachPrefsToken = token(`in` = it) }

    /** Whoever never saved has no `updatedAt` at all. */
    private fun token(`in`: JsonObject): String? = (`in`["updatedAt"] as? JsonPrimitive)?.takeIf { it.isString }?.contentOrNull

    /**
     * Two sessions can change two different settings of the one object. After a
     * conflict it is read again and [reapply] makes the same change to the new
     * state, instead of bringing the old one back.
     */
    suspend fun putCoachPrefs(raw: JsonObject, reapply: (JsonObject) -> JsonObject = { it }) {
        var body: Map<String, JsonElement> = raw
        withOptimisticConflictRetry(
            conflictCode = OptimisticConflictCode.coachPrefs,
            token = coachPrefsToken,
            write = { base ->
                // The token belongs into `baseUpdatedAt`; the column itself is the server's.
                val payload = JsonObject(body - "updatedAt")
                val echoed = api.send(APIRequest.put<JsonObject, JsonObject>("/api/auth/me/coach-prefs", body = OptimisticWriteBody(payload, baseUpdatedAt = base)))
                coachPrefsToken = token(`in` = echoed)
            },
            reread = {
                body = reapply(fetchCoachPrefsRaw())
                coachPrefsToken
            },
        )
    }

    /** Answers the object that was sent. */
    suspend fun setReminderSuggestionsEnabled(enabled: Boolean): JsonObject {
        val applied = applyingReminderSuggestionsEnabled(enabled, to = fetchCoachPrefsRaw())
        putCoachPrefs(applied) { fresh -> applyingReminderSuggestionsEnabled(enabled, to = fresh) }
        return applied
    }

    // MARK: - coach-prefs.reasoning, from `AICoachSettingsRepository+Reasoning.swift`

    /** Null on a server that does not know it. */
    suspend fun fetchCoachReasoning(): CoachReasoningState? = api.send(APIRequest.get<AuthMeCoachReasoning>("/api/auth/me")).coachReasoning

    /** Answers what the server allows of it. */
    suspend fun setCoachReasoning(level: CoachReasoningLevel): CoachReasoningState? {
        val apply = { prefs: JsonObject -> JsonObject(prefs + ("reasoning" to JsonPrimitive(level.rawValue))) }
        putCoachPrefs(apply(fetchCoachPrefsRaw()), reapply = apply)
        return fetchCoachReasoning()
    }

    companion object {
        /** Sets this one field. An older object without the part gets the one the server would make. */
        internal fun applyingReminderSuggestionsEnabled(enabled: Boolean, to: JsonObject): JsonObject {
            val reminder = to["reminderSuggestions"] as? JsonObject ?: JsonObject(
                mapOf(
                    "enabled" to JsonPrimitive(true),
                    "stopped" to JsonPrimitive(false),
                    "dismissedCadences" to JsonArray(emptyList()),
                    "lastSuggestedAt" to JsonNull,
                ),
            )
            return JsonObject(to + ("reminderSuggestions" to JsonObject(reminder + ("enabled" to JsonPrimitive(enabled)))))
        }
    }
}
