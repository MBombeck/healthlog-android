package dev.healthlog.android.services

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.media.AudioAttributes
import android.media.RingtoneManager
import dev.healthlog.android.util.localized

/**
 * Every kind of notification of the app, in one list. Sound and urgency belong
 * to the person once a channel exists, the app cannot change them any more. A
 * change needs a new [id].
 */
enum class NotificationChannels(val id: String, private val title: String, private val importance: Int) {
    /** A dose whose time has come. */
    dose("dose.v1", "Medication reminder", NotificationManager.IMPORTANCE_HIGH),

    /** The same for a medication with a critical alarm: rings like an alarm clock, also on a silent phone. */
    criticalDose("dose.critical.v1", "android.reminders.channel.critical", NotificationManager.IMPORTANCE_HIGH),
    lowSupply("supply.v1", "med.lowstock.title", NotificationManager.IMPORTANCE_DEFAULT),

    /** Asks in the evening how the day was. */
    mood("mood.v1", "Mood reminder", NotificationManager.IMPORTANCE_DEFAULT),

    /** A reading out of its range. A note on something that was just recorded, never an alarm: no sound. */
    outOfRange("range.v1", "threshold.nudge.settings.title", NotificationManager.IMPORTANCE_LOW),
    /** The session ended, a test. */
    notices("notices.v1", "android.reminders.channel.notices", NotificationManager.IMPORTANCE_DEFAULT),

    /** Health data on its way, only as long as Android asks for a notification about it. */
    healthSync("health.v1", "onboarding.progress.healthKit", NotificationManager.IMPORTANCE_LOW),
    ;

    /** Switched off in the settings of the system. */
    fun isOff(context: Context): Boolean =
        context.getSystemService(NotificationManager::class.java).getNotificationChannel(id)?.importance == NotificationManager.IMPORTANCE_NONE

    private fun build(): NotificationChannel = NotificationChannel(id, localized(title), importance).also { channel ->
        channel.enableVibration(importance >= NotificationManager.IMPORTANCE_DEFAULT)
        if (this != criticalDose) return@also
        // The system plays it as an alarm, so neither a silent phone nor "Do not disturb" mutes it.
        val sound = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
        channel.setSound(sound, AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build())
    }

    companion object {
        /** At every start of the process, so the names follow the language. */
        fun create(context: Context) = context.getSystemService(NotificationManager::class.java).createNotificationChannels(entries.map { it.build() })
    }
}
