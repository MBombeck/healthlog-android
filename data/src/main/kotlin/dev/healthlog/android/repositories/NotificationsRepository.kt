package dev.healthlog.android.repositories

import dev.healthlog.android.models.AuthNotificationPrefsPayload
import dev.healthlog.android.models.EmptyPayload
import dev.healthlog.android.models.NotificationPreferencesPayload
import dev.healthlog.android.models.NotificationStatusPayload
import dev.healthlog.android.models.medicationLowStockRunwayMax
import dev.healthlog.android.models.medicationLowStockRunwayMin
import dev.healthlog.android.services.APIClientProtocol
import dev.healthlog.android.services.APIRequest
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/** Which notifications the server sends, over which channel, and what the account has set about reminders. */
class NotificationsRepository(private val api: APIClientProtocol) {
    /** The last `updatedAt`. The next write names it and is refused when somebody else stored something since. */
    var currentPrefsToken: String? = null
        private set

    suspend fun preferences(): NotificationPreferencesPayload = api.send(APIRequest.get<NotificationPreferencesPayload>("/api/notifications/preferences"))

    suspend fun authNotificationPrefs(): AuthNotificationPrefsPayload =
        api.send(APIRequest.get<AuthNotificationPrefsPayload>("/api/auth/me/notification-prefs")).also { currentPrefsToken = it.updatedAt }

    /** Each writer owns one leaf and the server merges, so after a conflict the change still stands and only the token moves. */
    private suspend fun patchAuthNotificationPrefs(section: String, leaf: String, value: JsonPrimitive): AuthNotificationPrefsPayload = withOptimisticConflictRetry(
        conflictCode = OptimisticConflictCode.notificationPrefs,
        token = currentPrefsToken,
        write = { token ->
            val body = JsonObject(mapOf(section to JsonObject(mapOf(leaf to value))))
            api.send(APIRequest.patch<AuthNotificationPrefsPayload, _>("/api/auth/me/notification-prefs", OptimisticWriteBody(body, baseUpdatedAt = token)))
                .also { currentPrefsToken = it.updatedAt }
        },
        reread = { authNotificationPrefs().updatedAt },
    )

    /** Whether notifications of the server may carry figures such as the score of the morning. */
    suspend fun setNotificationContentDetailed(detailed: Boolean): AuthNotificationPrefsPayload = patchAuthNotificationPrefs(
        "content", "detail", JsonPrimitive(if (detailed) AuthNotificationPrefsPayload.Content.detailed else AuthNotificationPrefsPayload.Content.generic),
    )

    suspend fun setPreference(channelId: String, eventType: String, enabled: Boolean) {
        api.send(APIRequest.put<EmptyPayload, _>("/api/notifications/preferences", PreferenceBody(channelId, eventType, enabled)))
    }

    /** Null switches the warning off, which has to be said: a missing field changes nothing. */
    suspend fun setLowStockRunwayDays(days: Int?) {
        val value = days?.coerceIn(medicationLowStockRunwayMin, medicationLowStockRunwayMax)?.let(::JsonPrimitive) ?: JsonNull
        patchAuthNotificationPrefs("medication", "lowStockRunwayDays", value)
    }

    /** A full hour. */
    suspend fun setMoodReminderHour(hour: Int) {
        patchAuthNotificationPrefs("mood", "reminderHour", JsonPrimitive(hour.coerceIn(0, 23)))
    }

    /** Answers the span the server made of it, null when it does not say. */
    suspend fun setMedicationSnoozeMinutes(minutes: Int): Int? =
        patchAuthNotificationPrefs("medication", "snoozeMinutes", JsonPrimitive(MedicationSnooze.clamped(minutes))).medication?.snoozeMinutes

    suspend fun status(): NotificationStatusPayload = api.send(APIRequest.get<NotificationStatusPayload>("/api/notifications/status"))

    /** A channel the server paused or switched off tries again with the next notification. */
    suspend fun reEnableChannel(channelId: String) {
        api.send(APIRequest.post<EmptyPayload, _>("/api/notifications/status", ChannelBody(channelId)))
    }

    @Serializable
    private data class PreferenceBody(val channelId: String, val eventType: String, val enabled: Boolean)

    @Serializable
    private data class ChannelBody(val channelId: String)
}

// omitted: setMeasurementReminderClientManaged, MeasurementReminderPrefs, setMedicationClientManaged, releaseMedicationClientManagedOnSignOut, MedicationClientManagedBody, MedicationPrefs, clientManaged: silence the push of an iPhone; this app never does
// omitted: baseUpdatedAt, medication, measurementReminder, mood, content, detail, snoozeMinutes, lowStockRunwayDays, MoodPrefs, reminderHour: the bodies are built from their two words, see patchAuthNotificationPrefs
