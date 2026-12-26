package dev.healthlog.android.models

import dev.healthlog.android.util.HandWrittenCodable
import dev.healthlog.android.util.KeyedDecodingContainer
import dev.healthlog.android.util.KeyedEncodingContainer
import dev.healthlog.android.util.tryOrNull
import kotlinx.serialization.Serializable

/** A way the server sends notifications on: Telegram, ntfy, e-mail, the push of an iPhone. */
@Serializable
data class NotificationChannel(val id: String, val type: String, val label: String, val enabled: Boolean, val globallyEnabled: Boolean)

/** Whether one event goes over one channel. */
@Serializable
data class NotificationPreference(val channelId: String, val eventType: String, val enabled: Boolean)

/** `GET /api/auth/me/notification-prefs`, as far as this app reads it. */
@Serializable
data class AuthNotificationPrefsPayload(
    val medication: Medication? = null,
    val mood: Mood? = null,
    val content: Content? = null,
    /** Goes back with the next write, so it never overwrites what another device stored meanwhile. */
    val updatedAt: String? = null,
) {
    @Serializable
    data class Medication(
        /** Days of supply from which on the server warns. Null is off. */
        val lowStockRunwayDays: Int? = null,
        val snoozeMinutes: Int? = null,
        val reorderLeadDays: Int? = null,
    )

    @Serializable
    data class Mood(
        /** The full hour of the evening reminder, by the clock on the wall. */
        val reminderHour: Int? = null,
    )

    /** What a notification may show: `generic` names what it is about, `detailed` adds figures. */
    @Serializable
    data class Content(val detail: String? = null) {
        companion object {
            const val generic = "generic"
            const val detailed = "detailed"
        }
    }

    /** Null when the server does not know the setting. A word this app does not know is the default. */
    val contentDetailed: Boolean?
        get() = content?.let { it.detail == Content.detailed }

    /** Null on a server that does not know the hour. */
    val moodReminderHour: Int?
        get() = mood?.reminderHour?.coerceIn(0, 23)

    val lowStockRunwayDays: Int?
        get() = medication?.lowStockRunwayDays?.coerceIn(1, 60)
}

/** The bounds of the server for the low supply warning, in days. */
const val medicationLowStockRunwayMin = 1
const val medicationLowStockRunwayMax = 60

/** The value of somebody who never chose one. */
const val medicationLowStockRunwayDefault = 7

/** `GET /api/notifications/preferences`: the channels, the events, and which goes over which. */
@Serializable(with = NotificationPreferencesPayload.Serializer::class)
data class NotificationPreferencesPayload(
    val channels: List<NotificationChannel>,
    val preferences: List<NotificationPreference>,
    val eventTypes: List<String>,
    /** What the server does with an event nobody has decided on. */
    val eventDefaults: Map<String, Boolean>? = null,
) {
    /** Only what somebody has chosen. Read [effectiveEnabled] for a switch. */
    fun isEnabled(channelId: String, eventType: String): Boolean =
        preferences.firstOrNull { it.channelId == channelId && it.eventType == eventType }?.enabled ?: false

    /** As the server decides: the choice, else its default. */
    fun effectiveEnabled(channelId: String, eventType: String): Boolean =
        preferences.firstOrNull { it.channelId == channelId && it.eventType == eventType }?.enabled
            ?: eventDefaults?.get(eventType)
            ?: NotificationEventDefaults.isOn(eventType)

    internal object Serializer : HandWrittenCodable<NotificationPreferencesPayload>("NotificationPreferencesPayload") {
        override fun init(c: KeyedDecodingContainer) = NotificationPreferencesPayload(
            channels = c.decode<List<NotificationChannel>>("channels"),
            preferences = c.decode<List<NotificationPreference>>("preferences"),
            eventTypes = c.decode<List<String>>("eventTypes"),
            // A map that cannot be read is the same as none.
            eventDefaults = tryOrNull { c.decodeIfPresent<Map<String, Boolean>>("eventDefaults") },
        )

        override fun encode(value: NotificationPreferencesPayload, c: KeyedEncodingContainer) {
            c.encode(value.channels, "channels")
            c.encode(value.preferences, "preferences")
            c.encode(value.eventTypes, "eventTypes")
            c.encodeIfPresent(value.eventDefaults, "eventDefaults")
        }
    }
}

/** The defaults of a server that does not send its own. An event this app does not know is on, as there. */
object NotificationEventDefaults {
    private val offByDefault = setOf(
        "PERSONAL_RECORD", "MOOD_REMINDER", "CYCLE_PERIOD_SOON", "CYCLE_PERIOD_CONFIRM", "CYCLE_FERTILE_SOON", "DAILY_BRIEFING",
    )

    fun isOn(eventType: String): Boolean = eventType !in offByDefault
}

// omitted: MoodNotificationPrefs, defaultMoodReminderHour: the list of the channels carries no hour; AuthNotificationPrefsPayload has it and MoodReminderPrefStore the default
// omitted: clientManaged, deliveryDefault, medicationClientManaged, medicationReminderDelivery: this app never tells the server to keep quiet, see MedicationReminderDeliveryPolicy
// omitted: MeasurementReminder, measurementReminder, measurementReminderClientManaged: silences the push of the iPhone; this app gets none
