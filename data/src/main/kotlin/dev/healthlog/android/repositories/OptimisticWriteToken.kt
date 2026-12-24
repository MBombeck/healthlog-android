package dev.healthlog.android.repositories

import dev.healthlog.android.services.HLLog
import dev.healthlog.android.util.HLError
import dev.healthlog.android.util.hlJson
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.encodeToJsonElement
import kotlinx.serialization.json.jsonObject

// Writes that name the state they were made from (`baseUpdatedAt`). Without the
// field the server writes whatever comes, with it a newer state answers 409 and
// nothing is written. A null in its place is refused with 422.

/** [payload] with the token beside its own fields, and without the field when there is none. */
internal inline fun <reified Payload> OptimisticWriteBody(payload: Payload, baseUpdatedAt: String?): JsonObject {
    val fields = hlJson.encodeToJsonElement(payload).jsonObject
    return if (baseUpdatedAt == null) fields else JsonObject(fields + ("baseUpdatedAt" to JsonPrimitive(baseUpdatedAt)))
}

/** The `errorCode` of a conflict, one per route. */
internal object OptimisticConflictCode {
    const val aboutMe = "about_me_conflict"
    const val coachPrefs = "coach_prefs_conflict"
    const val dashboardLayout = "dashboard_layout_conflict"
    const val insightsLayout = "insights_layout_conflict"
    const val medicationLayout = "medication_layout_conflict"
    const val notificationPrefs = "notification_prefs_conflict"
    const val healthScoreConfig = "health_score_config_conflict"
    const val modules = "modules_conflict"
    const val aboutMe = "about_me_conflict"
    const val moodTagLayout = "mood_tag_layout_conflict"
}

internal fun HLError.isOptimisticConflict(code: String): Boolean = this is HLError.Server && status == 409 && this.code == code

/**
 * After a conflict the state is read again and the change sent once more. The
 * read can hand back the token that just failed; then a second try would be the
 * same request, and it stops there.
 */
internal suspend fun <Value> withOptimisticConflictRetry(
    conflictCode: String,
    token: String?,
    maxAttempts: Int = 2,
    write: suspend (String?) -> Value,
    reread: suspend () -> String?,
): Value {
    var current = token
    var attempt = 0
    while (true) {
        attempt += 1
        try {
            return write(current)
        } catch (error: HLError) {
            if (!error.isOptimisticConflict(conflictCode)) throw error
            if (attempt >= maxOf(1, maxAttempts)) throw conflictGiveUp(conflictCode, stop = "attemptsExhausted")
            val fresh = reread()
            if (fresh == current) throw conflictGiveUp(conflictCode, stop = "tokenDidNotAdvance")
            current = fresh
        }
    }
}

private fun conflictGiveUp(conflictCode: String, stop: String): HLError {
    HLLog.api.warning("Optimistic write gave up: code=$conflictCode stop=$stop")
    return HLError.WriteConflictUnresolved(conflictCode)
}

// omitted: OptimisticRetryStop: its two words stand where it stops
// omitted: invalidBaseToken, isInvalidBaseToken: a token is never sent as null, see OptimisticWriteBody
