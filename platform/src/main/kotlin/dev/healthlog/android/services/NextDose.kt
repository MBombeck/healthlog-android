package dev.healthlog.android.services

import android.app.PendingIntent
import dev.healthlog.android.models.DoseAlarm
import java.time.Instant

/** One dose for the widget. What a tap does is what the same button in the notification does. */
class NextDose internal constructor(
    private val alarm: DoseAlarm,
    private val words: NotificationContentPrivacy.Text,
    /** It rang and waits for an answer. Before that there is nothing to take. */
    val isDue: Boolean,
    /** The server was last heard then, and not since: what it says may have changed. */
    val asOf: Instant?,
    private val notification: DoseNotification,
) {
    val name: String get() = words.title

    /** Empty when names are hidden, or when the plan has none. */
    val dose: String get() = words.body
    val at: Instant get() = alarm.occurrence
    val key: String get() = alarm.doseKey

    /** The card of the medication. */
    fun open(): PendingIntent = notification.landing(alarm)

    /** Records the dose. Two taps with the same [answerID] are one dose. */
    fun take(answerID: String): PendingIntent = notification.answer(DoseNotification.Button.take, alarm, answerID)
}
