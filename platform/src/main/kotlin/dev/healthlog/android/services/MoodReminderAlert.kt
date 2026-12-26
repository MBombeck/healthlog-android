package dev.healthlog.android.services

import dev.healthlog.android.cache.DoseReminderStore.Mood
import java.time.Instant
import java.time.ZoneId

/** Asks in the evening how the day was, once a day, and not when it has been said already. */
object MoodReminderAlert {
    /** The alarm and the notification. */
    const val id = "mood-reminder-local"

    /** Seconds of "Snooze 1 h". */
    const val snoozeInterval = 60L * 60

    /** Rings what is due and says when it rings next. */
    fun reconcile(mood: Mood, now: Instant, zone: ZoneId, notification: DoseNotification): Mood {
        val soon = now.plusSeconds(1)
        val due = mood.armedAt?.takeIf { it <= soon }
        val isSnoozed = due != null && due == mood.snoozedUntil
        val isAnswered = mood.lastEntryAt?.atZone(zone)?.toLocalDate() == now.atZone(zone).toLocalDate()
        if (isAnswered) {
            notification.withdrawMood()
        } else if (due != null && now <= due.plusSeconds(DoseReminders.lateRing.toLong()) && notification.isAllowed(NotificationChannels.mood)) {
            notification.showMood(isSnoozed)
        }
        val rung = mood.copy(
            snoozedUntil = mood.snoozedUntil?.takeIf { it > soon && !isAnswered },
            rangFor = if (due != null && !isSnoozed) due else mood.rangFor,
        )
        return rung.copy(armedAt = next(rung, soon, zone))
    }

    /** The hour is one of the clock on the wall, so it moves with the phone and with the summer time. */
    private fun next(mood: Mood, soon: Instant, zone: ZoneId): Instant {
        val today = soon.atZone(zone).toLocalDate()
        val evening = (0L..2L).map { today.plusDays(it).atTime(mood.hour.coerceIn(0, 23), 0).atZone(zone).toInstant() }.first { it > soon && it != mood.rangFor }
        return listOfNotNull(evening, mood.snoozedUntil).min()
    }
}
