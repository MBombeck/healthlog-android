package dev.healthlog.android.services

import android.app.AlarmManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.UserManager
import dev.healthlog.android.cache.ReminderLog
import dev.healthlog.android.stores.AppContainer
import dev.healthlog.android.stores.refreshForReminders
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

private val receivers = CoroutineScope(SupervisorJob() + Dispatchers.Default)

/** Android ends a receiver after ten seconds. What takes longer goes on as a job. */
internal val receiverTime: Duration = 8.seconds

/** The process stays awake until [body] is done, or until its time is up. */
internal fun BroadcastReceiver.finishing(body: suspend () -> Unit) {
    val pending = goAsync()
    receivers.launch {
        try {
            withTimeoutOrNull(receiverTime) { body() }
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (error: Exception) {
            HLLog.notifications.error("A reminder receiver failed: ${error.javaClass.simpleName}")
        } finally {
            pending?.finish()
        }
    }
}

/** Null before the first unlock. Asked on the main thread, where the container is built. */
internal fun Context.openContainer(): AppContainer? =
    if (getSystemService(UserManager::class.java).isUserUnlocked) (applicationContext as? HealthLogHost)?.container else null

/**
 * A dose is due. The notification comes at once and from what lies on the
 * phone. Only then the server is asked whether somebody recorded the dose
 * elsewhere; if so, the notification goes again.
 */
class DoseAlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != DoseAlarmScheduler.action) return
        val container = context.openContainer()
        finishing {
            val reminders = DoseReminders.of(context)
            reminders.rearm(ReminderLog.Cause.alarm)
            coroutineScope {
                val refresh = launch { container?.refreshForReminders() }
                reminders.makeHeard(asked = refresh::join)
            }
        }
    }
}

/**
 * Everything after which the alarms have to be set anew. Android forgets them
 * with a restart and an update, and moves none when the clock or the zone does.
 */
class ReminderRestoreReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val cause = cause(intent.action) ?: return
        // The buttons of a notification read the settings of the app, so it has to be there first.
        context.openContainer()
        finishing {
            val reminders = DoseReminders.of(context)
            reminders.rearm(cause)
            reminders.makeHeard()
        }
    }

    companion object {
        /** Null for anything else somebody may send. */
        fun cause(action: String?): ReminderLog.Cause? = when (action) {
            Intent.ACTION_LOCKED_BOOT_COMPLETED -> ReminderLog.Cause.lockedBoot
            Intent.ACTION_BOOT_COMPLETED -> ReminderLog.Cause.boot
            Intent.ACTION_MY_PACKAGE_REPLACED -> ReminderLog.Cause.update
            Intent.ACTION_TIME_CHANGED -> ReminderLog.Cause.clock
            Intent.ACTION_TIMEZONE_CHANGED -> ReminderLog.Cause.timeZone
            // Comes only when the right is given. Taken away, Android ends the app and drops its alarms without a word; the next refresh notices.
            AlarmManager.ACTION_SCHEDULE_EXACT_ALARM_PERMISSION_STATE_CHANGED -> ReminderLog.Cause.access
            else -> null
        }
    }
}

/** Take, later and skip in a notification. */
class DoseActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val button = DoseNotification.Button.entries.firstOrNull { it.action == intent.action } ?: return
        val doseKey = intent.getStringExtra(DoseNotification.doseKeyExtra) ?: return
        val answerID = intent.getStringExtra(DoseNotification.answerIDExtra) ?: return
        val container = context.openContainer() ?: return
        finishing { DoseActions(container, DoseReminders.of(context)).perform(button, doseKey, answerID) }
    }
}

/** Later and "not today" under the question about the mood. */
class MoodActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val button = DoseNotification.MoodButton.entries.firstOrNull { it.action == intent.action } ?: return
        // The words of the next one read the settings of the app, so it has to be there first.
        context.openContainer() ?: return
        finishing {
            when (button) {
                DoseNotification.MoodButton.snooze -> DoseReminders.of(context).snoozeMood()
                DoseNotification.MoodButton.skip -> DoseReminders.of(context).withdrawMood()
            }
        }
    }
}
