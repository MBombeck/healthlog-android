package dev.healthlog.android.services

import android.app.NotificationManager
import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack
import android.os.VibrationEffect
import android.os.Vibrator
import dev.healthlog.android.util.tryOrNull
import kotlin.math.PI
import kotlin.math.sin
import kotlinx.coroutines.delay

/** What a person decided about the sound of a critical dose. An answer and no fault, so nothing here goes around it. */
enum class CriticalSilence { soundTakenAway, volumeZero, doNotDisturb, call }

/** Whether an alarm can be heard, and one of our own for when the system makes none. */
interface AlarmSound {
    /** Null: the person wants to hear it. */
    fun wantedSilence(): CriticalSilence?

    /** Something on this phone rings as an alarm right now. */
    fun isRinging(): Boolean

    /** Rings and shakes for as long as [goesOn] says so. */
    suspend fun ring(goesOn: () -> Boolean)
}

/**
 * The system plays the sound of a notification, and it does not say when it
 * leaves that out: no tone is chosen or the file is gone, another app holds the
 * sound for itself, or something has switched the sounds of all notifications
 * off. So the tone here is calculated. It needs no file and waits for nobody.
 */
class PhoneAlarmSound(private val context: Context) : AlarmSound {
    private val audio = context.getSystemService(AudioManager::class.java)
    private val asAlarm = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build()

    override fun wantedSilence(): CriticalSilence? {
        val notifications = context.getSystemService(NotificationManager::class.java)
        val kind = notifications.getNotificationChannel(NotificationChannels.criticalDose.id)
        val lettingAlarmsThrough = when (notifications.currentInterruptionFilter) {
            NotificationManager.INTERRUPTION_FILTER_NONE -> false
            // What cannot be read counts as a no.
            NotificationManager.INTERRUPTION_FILTER_PRIORITY ->
                tryOrNull { notifications.notificationPolicy.priorityCategories and NotificationManager.Policy.PRIORITY_CATEGORY_ALARMS != 0 } ?: false
            else -> true
        }
        return when {
            kind != null && (kind.sound == null || kind.importance < NotificationManager.IMPORTANCE_DEFAULT) -> CriticalSilence.soundTakenAway
            audio.getStreamVolume(AudioManager.STREAM_ALARM) == 0 -> CriticalSilence.volumeZero
            !lettingAlarmsThrough -> CriticalSilence.doNotDisturb
            audio.mode != AudioManager.MODE_NORMAL -> CriticalSilence.call
            else -> null
        }
    }

    /** Android names the players of other apps too, without saying whose they are. */
    override fun isRinging(): Boolean = audio.activePlaybackConfigurations.any { it.audioAttributes.usage == AudioAttributes.USAGE_ALARM }

    override suspend fun ring(goesOn: () -> Boolean) {
        if (!goesOn()) return
        HLLog.notifications.warning("A critical dose is silent, the app rings itself")
        val vibrator = context.getSystemService(Vibrator::class.java)
        // Each of the two has to work without the other. The sound is not asked for with a focus, so nobody can refuse it.
        val track = tryOrNull { tone().also(AudioTrack::play) }
        if (track == null) HLLog.notifications.error("The phone refuses the tone of a critical dose")
        @Suppress("DEPRECATION") // What takes its place came with Android 13.
        tryOrNull { vibrator.vibrate(VibrationEffect.createWaveform(longArrayOf(0, 400, 400), 0), asAlarm) }
        try {
            while (goesOn()) delay(200)
        } finally {
            tryOrNull { vibrator.cancel() }
            track?.release()
        }
    }

    /** Two short beeps and a pause, over and over. */
    private fun tone(): AudioTrack {
        val samples = ShortArray(rate) { at ->
            val isOn = at < rate / 5 || at in rate * 3 / 10 until rate / 2
            if (isOn) (sin(2 * PI * 880 * at / rate) * Short.MAX_VALUE * 0.8).toInt().toShort() else 0
        }
        val track = AudioTrack.Builder()
            .setAudioAttributes(asAlarm)
            .setAudioFormat(AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_16BIT).setSampleRate(rate).setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build())
            .setTransferMode(AudioTrack.MODE_STATIC)
            .setBufferSizeInBytes(samples.size * Short.SIZE_BYTES)
            .build()
        track.write(samples, 0, samples.size)
        // Minus one is "for ever".
        track.setLoopPoints(0, samples.size, -1)
        return track
    }

    private companion object {
        /** Samples in a second, and the tone is one second long. */
        const val rate = 22_050
    }
}
