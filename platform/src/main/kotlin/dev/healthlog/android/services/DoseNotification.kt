package dev.healthlog.android.services

import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.graphics.drawable.Icon
import android.net.Uri
import android.provider.Settings
import android.service.notification.StatusBarNotification
import dev.healthlog.android.models.DoseAlarm
import dev.healthlog.android.models.Medication
import dev.healthlog.android.models.plannedDose
import dev.healthlog.android.platform.R
import dev.healthlog.android.repositories.MedicationAlreadyTaken
import dev.healthlog.android.repositories.MedicationSnooze
import dev.healthlog.android.services.thresholdnudge.ThresholdNudgeContent
import dev.healthlog.android.util.HLClock
import dev.healthlog.android.util.ProfileTimeZoneBox
import dev.healthlog.android.util.localized
import java.time.Instant
import java.util.UUID

/** What a notification of the app looks like. Built from what lies on the phone, never from an answer of the server. */
class DoseNotification(private val context: Context) {
    private val notifications = context.getSystemService(NotificationManager::class.java)

    /** The three buttons of iOS. */
    enum class Button(val action: String) {
        take("dev.healthlog.android.DOSE_TAKE"),
        snooze("dev.healthlog.android.DOSE_SNOOZE"),
        skip("dev.healthlog.android.DOSE_SKIP"),
    }

    /** The two answers to the question about the mood that need no page. */
    enum class MoodButton(val action: String) {
        snooze("dev.healthlog.android.MOOD_SNOOZE"),
        skip("dev.healthlog.android.MOOD_SKIP"),
    }

    /** Whether the phone shows a notification of this kind. It drops what somebody switched off without a word. */
    fun isAllowed(channel: NotificationChannels): Boolean = notifications.areNotificationsEnabled() && !channel.isOff(context)

    fun isAllowed(alarm: DoseAlarm): Boolean = isAllowed(channel(alarm))

    /** Another one after every start of the phone and every update of the app: both empty the shade. */
    val shadeID: String
        get() = "${Settings.Global.getInt(context.contentResolver, Settings.Global.BOOT_COUNT, 0)}.${context.packageManager.getPackageInfo(context.packageName, 0).lastUpdateTime}"

    private fun channel(alarm: DoseAlarm): NotificationChannels = if (alarm.isCritical) NotificationChannels.criticalDose else NotificationChannels.dose

    /**
     * [quietly] after the neutral one rang already, or when a refused dose is offered again.
     * [reason]: why an answer did not count, for one that comes back. True when it has to ring as an alarm.
     */
    fun show(alarm: DoseAlarm, medication: Medication, quietly: Boolean = false, reason: String? = null): Boolean {
        notifications.notify(alarm.doseKey, doseID, build(alarm, medication, quietly, reason))
        return alarm.isCritical && !quietly
    }

    /** Somebody has taken the sound away in the settings of the system. That is an answer, no fault. */
    fun isMutedByHand(): Boolean = notifications.getNotificationChannel(NotificationChannels.criticalDose.id)
        ?.let { it.sound == null || it.importance < NotificationManager.IMPORTANCE_DEFAULT } ?: false

    internal fun build(alarm: DoseAlarm, medication: Medication, quietly: Boolean = false, reason: String? = null): Notification {
        val dose = NotificationContentPrivacy.apply(named(alarm, medication), NotificationContentPrivacy.Kind.reminder)
        // The words are the server's and could name what the person wants hidden. That nothing was saved is said in any case.
        val told = reason?.let { if (NotificationContentPrivacy.isOn()) localized("med.action_not_saved.title") else it }
        val text = if (told == null) dose else dose.copy(body = listOf(dose.body, told).filter { it.isNotEmpty() }.joinToString("\n"))
        val channel = channel(alarm)
        val builder = builder(channel, text)
            .setWhen(alarm.occurrence.toEpochMilli())
            .setShowWhen(true)
            .setCategory(if (alarm.isCritical) Notification.CATEGORY_ALARM else Notification.CATEGORY_REMINDER)
            .setContentIntent(landing(alarm))
            // On a locked phone that hides what is private, and while the screen is shared.
            .setPublicVersion(builder(channel, neutral).build())
            .setOngoing(alarm.isCritical)
        // One id per notification, so two taps are one dose, and another ring of the same dose is another answer.
        val answerID = UUID.randomUUID().toString()
        for ((button, title) in listOf(
            Button.take to localized("med.dose.action.take"),
            // "Remind me later (30 min)" is cut off here: the three buttons share one line, where iOS lists them. So it is the word of the iOS alarm.
            Button.snooze to localized("alarm.action.snooze"),
            Button.skip to localized("med.dose.action.skip"),
        )) builder.addAction(Notification.Action.Builder(null as Icon?, title, answer(button, alarm, answerID)).build())
        if (quietly) builder.quiet()
        return builder.build().also {
            // Rings until somebody answers, as an alarm does.
            if (alarm.isCritical && !quietly) it.flags = it.flags or Notification.FLAG_INSISTENT
        }
    }

    /** Name and dose. An alarm says it in one line, as on iOS. */
    private fun named(alarm: DoseAlarm, medication: Medication): NotificationContentPrivacy.Text {
        val hidesName = LockScreenPrivacy.hideMedicationName()
        // A time of the plan stands on the clock of this phone, one of the server on that of the account.
        val dose = medication.plannedDose(alarm.slot ?: alarm.occurrence, if (alarm.slot != null) ProfileTimeZoneBox.shared.account else HLClock.deviceZone()).text
        if (!alarm.isCritical) return if (hidesName) neutral else NotificationContentPrivacy.Text(medication.name, dose)
        val title = when {
            hidesName || medication.name.isBlank() -> localized("alarm.med.title")
            dose.isEmpty() -> localized("%@ due", medication.name.trim())
            else -> localized("%@ (%@) due", medication.name.trim(), dose)
        }
        return NotificationContentPrivacy.Text(title, "")
    }

    private val neutral: NotificationContentPrivacy.Text
        get() = NotificationContentPrivacy.Text(localized("Medication reminder"), "")

    /** Before the first unlock. Names nothing and offers nothing, there is no store to write to yet. */
    fun showLocked() = notifications.notify(
        lockedTag, doseID,
        builder(NotificationChannels.dose, NotificationContentPrivacy.Text(localized("android.reminders.locked.title"), ""))
            .setCategory(Notification.CATEGORY_REMINDER)
            .build(),
    )

    fun withdrawLocked() = notifications.cancel(lockedTag, doseID)

    fun withdraw(alarm: DoseAlarm) = withdraw(alarm.doseKey)

    fun withdraw(doseKey: String) = notifications.cancel(doseKey, doseID)

    fun withdrawAll() = notifications.cancelAll()

    /** The doses that stand in the shade right now. */
    fun shown(): Set<String> = notifications.activeNotifications.filter { it.id == doseID }.mapNotNull(StatusBarNotification::getTag).toSet()

    /** A tap on "Take" for a dose somebody recorded before. Nothing was written, and no page is there to say so. */
    fun showAlreadyTaken(already: MedicationAlreadyTaken) {
        val text = NotificationContentPrivacy.apply(
            NotificationContentPrivacy.Text(localized("med.already_taken.title"), already.message), NotificationContentPrivacy.Kind.healthData,
        )
        notifications.notify("med-already-taken-${UUID.randomUUID()}", noticeID, builder(NotificationChannels.notices, text).setContentIntent(openApp(context)).quiet().build())
    }

    /** Nothing was saved and nothing will be. Names no medication and no dose, so there is nothing to hide. */
    fun showNotSaved() = notifications.notify(
        "med-not-saved-${UUID.randomUUID()}", noticeID,
        builder(NotificationChannels.notices, NotificationContentPrivacy.Text(localized("med.action_not_saved.title"), localized("med.action_not_saved.body")))
            .setContentIntent(openApp(context))
            .build(),
    )

    /** Without days it is the minimum of the person that is not reached. */
    fun showLowSupply(medication: Medication, runwayDays: Int?) {
        val body = if (LockScreenPrivacy.hideMedicationName()) {
            localized("med.lowstock.push.body.hidden")
        } else if (runwayDays == null) {
            "${medication.name}: ${localized("med.inventory.minimum.below")}"
        } else {
            localized("med.lowstock.push.body", medication.name, runwayDays)
        }
        val text = NotificationContentPrivacy.apply(NotificationContentPrivacy.Text(localized("med.lowstock.push.title"), body), NotificationContentPrivacy.Kind.healthData)
        notifications.notify("low-supply-local.${medication.id}", noticeID, builder(NotificationChannels.lowSupply, text).setContentIntent(landing(medication.id, null)).build())
    }

    fun withdrawLowSupply(medicationID: String) = notifications.cancel("low-supply-local.$medicationID", noticeID)

    /** One at a time. Its buttons are those of iOS. */
    fun showMood(isSnoozed: Boolean, quietly: Boolean = false) {
        val words = if (isSnoozed) {
            NotificationContentPrivacy.Text(localized("How are you feeling right now?"), localized("Log your mood quickly."))
        } else {
            NotificationContentPrivacy.Text(localized("How are you feeling?"), localized("Take a moment to log your mood for today."))
        }
        val builder = builder(NotificationChannels.mood, NotificationContentPrivacy.apply(words, NotificationContentPrivacy.Kind.reminder))
            .setCategory(Notification.CATEGORY_REMINDER)
            .setContentIntent(moodLanding())
        for ((title, answer) in listOf(
            localized("Log mood") to moodLanding(), localized("Snooze 1 h") to answer(MoodButton.snooze), localized("Skip today") to answer(MoodButton.skip),
        )) builder.addAction(Notification.Action.Builder(null as Icon?, title, answer).build())
        if (quietly) builder.quiet()
        notifications.notify(MoodReminderAlert.id, noticeID, builder.build())
    }

    fun withdrawMood() = notifications.cancel(MoodReminderAlert.id, noticeID)

    fun showsMood(): Boolean = notifications.activeNotifications.any { it.tag == MoodReminderAlert.id }

    /** One for each marker and side, the newer in the place of the older. A tap leads to the laboratory. */
    fun showThresholdNudge(content: ThresholdNudgeContent, breachKey: String) {
        val text = NotificationContentPrivacy.apply(NotificationContentPrivacy.Text(content.title, content.body), NotificationContentPrivacy.Kind.healthData)
        val intent = appIntent(context).setData(content.deepLink?.let(Uri::parse))
        val tap = PendingIntent.getActivity(context, 0, intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        notifications.notify("threshold-nudge.$breachKey", noticeID, builder(NotificationChannels.outOfRange, text).setContentIntent(tap).build())
    }
    /** One at a time. Names no medication and no account. */
    fun showSessionEnded() = notifications.notify(
        "hl.session.ended", noticeID,
        builder(NotificationChannels.notices, NotificationContentPrivacy.Text(localized("session.ended.notification.title"), localized("session.ended.notification.body")))
            .setContentIntent(openApp(context))
            .build(),
    )

    /** What is planned could not be read. It makes a sound once, however often the phone looks. */
    fun showUnreadable() = notifications.notify(
        unreadableTag, noticeID,
        builder(NotificationChannels.notices, NotificationContentPrivacy.Text(localized("android.reminders.unreadable.title"), localized("android.reminders.unreadable.body")))
            .setContentIntent(openApp(context))
            .setOnlyAlertOnce(true)
            .build(),
    )

    fun withdrawUnreadable() = notifications.cancel(unreadableTag, noticeID)

    /** From the settings: whether anything arrives at all, on the channel a dose uses. */
    fun showTest() = notifications.notify(
        "healthlog.test", noticeID,
        builder(NotificationChannels.dose, NotificationContentPrivacy.Text(localized("HealthLog — Test"), localized("If you see this, your notifications work.")))
            .setContentIntent(openApp(context))
            .build(),
    )

    private fun builder(channel: NotificationChannels, text: NotificationContentPrivacy.Text): Notification.Builder {
        val builder = Notification.Builder(context, channel.id)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(text.title)
            .setVisibility(Notification.VISIBILITY_PRIVATE)
            .setAutoCancel(true)
        if (text.body.isNotEmpty()) builder.setContentText(text.body).setStyle(Notification.BigTextStyle().bigText(text.body))
        return builder
    }

    /** Appears without a sound: only the summary of its group would make one, and there is none. */
    private fun Notification.Builder.quiet(): Notification.Builder = setGroup("quiet").setGroupAlertBehavior(Notification.GROUP_ALERT_SUMMARY)

    private fun answer(button: Button, alarm: DoseAlarm, answerID: String): PendingIntent = PendingIntent.getBroadcast(
        context, 0,
        Intent(context, DoseActionReceiver::class.java)
            .setAction(button.action)
            .setData(Uri.fromParts("dose", alarm.doseKey, null))
            .putExtra(doseKeyExtra, alarm.doseKey)
            .putExtra(answerIDExtra, answerID),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    private fun answer(button: MoodButton): PendingIntent = PendingIntent.getBroadcast(
        context, 0, Intent(context, MoodActionReceiver::class.java).setAction(button.action), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    private fun moodLanding(): PendingIntent = PendingIntent.getActivity(
        context, 0, appIntent(context).setData(Uri.fromParts("mood", MoodReminderAlert.id, null)).putExtra(moodExtra, true),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    private fun landing(alarm: DoseAlarm): PendingIntent = landing(alarm.medicationId, alarm.booking().scheduledFor)

    private fun landing(medicationID: String, slot: Instant?): PendingIntent {
        val intent = appIntent(context)
            .setData(Uri.fromParts("dose", "$medicationID@${slot?.epochSecond}", null))
            .putExtra(medicationIDExtra, medicationID)
        if (slot != null) intent.putExtra(slotExtra, slot.toEpochMilli())
        return PendingIntent.getActivity(context, 0, intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
    }

    /** What a tap on a reminder asks for: the medication, and the dose if it named one. */
    data class Landing(val medicationID: String, val slot: Instant?)

    companion object {
        private const val doseID = 1
        private const val noticeID = 2
        private const val unreadableTag = "hl.reminders.unreadable"
        private const val lockedTag = "locked"
        internal const val doseKeyExtra = "doseKey"
        internal const val answerIDExtra = "answerID"
        private const val medicationIDExtra = "medicationID"
        private const val slotExtra = "slot"
        private const val moodExtra = "mood"

        private fun appIntent(context: Context): Intent = Intent(context, (context.applicationContext as HealthLogHost).mainActivity)
            .setAction(Intent.ACTION_VIEW)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)

        /** The app as it was left. */
        fun openApp(context: Context): PendingIntent = PendingIntent.getActivity(context, 0, appIntent(context), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)

        /** Whether somebody wants to say how they feel. Read once, as [landing]. */
        fun asksForMood(intent: Intent?): Boolean {
            if (intent?.getBooleanExtra(moodExtra, false) != true) return false
            intent.removeExtra(moodExtra)
            return true
        }

        /** A tap on the notice about a reading out of its range. Read once, as [landing]. */
        fun leadsToLabs(intent: Intent?): Boolean {
            if (intent?.data?.toString() != "healthlog://labs") return false
            intent.data = null
            return true
        }
        /** Null for any other way the app was opened. Read once: turning the phone must not lead there again. */
        fun landing(intent: Intent?): Landing? {
            if (intent == null) return null
            val medicationID = intent.getStringExtra(medicationIDExtra) ?: return null
            val slot = intent.getLongExtra(slotExtra, -1).takeIf { it >= 0 }?.let(Instant::ofEpochMilli)
            intent.removeExtra(medicationIDExtra)
            return Landing(medicationID, slot)
        }
    }
}
// inlined: buildThresholdNudgeRequest, scheduleThresholdNudge, thresholdNudgeIdentifierPrefix: showThresholdNudge, asked for by DoseReminders.sayOutOfRange
