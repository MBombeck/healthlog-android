package dev.healthlog.android.screens.notifications

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import dev.healthlog.android.designsystem.DatePicker
import dev.healthlog.android.designsystem.DatePickerComponent
import dev.healthlog.android.designsystem.Font
import dev.healthlog.android.designsystem.HLCard
import dev.healthlog.android.designsystem.HLCardLayout
import dev.healthlog.android.designsystem.HLFormPicker
import dev.healthlog.android.designsystem.HLLayout
import dev.healthlog.android.designsystem.HLRow
import dev.healthlog.android.designsystem.HLRowTitle
import dev.healthlog.android.designsystem.HLSettingsActionRow
import dev.healthlog.android.designsystem.HLSettingsToggleRow
import dev.healthlog.android.designsystem.HLSpace
import dev.healthlog.android.designsystem.HLText
import dev.healthlog.android.designsystem.HLTextRole
import dev.healthlog.android.designsystem.Image
import dev.healthlog.android.designsystem.Stepper
import dev.healthlog.android.designsystem.Text
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.models.ReminderAccess
import dev.healthlog.android.models.medicationLowStockRunwayMax
import dev.healthlog.android.models.medicationLowStockRunwayMin
import dev.healthlog.android.repositories.MedicationSnooze
import dev.healthlog.android.services.LockScreenPrivacy
import dev.healthlog.android.services.NotificationContentPrivacy
import dev.healthlog.android.services.thresholdnudge.ThresholdNudgePrefStore
import dev.healthlog.android.util.HLClock
import dev.healthlog.android.util.Task
import dev.healthlog.android.util.localized

/** Whether notifications come, and what else keeps a reminder from being on time. */
@Composable
internal fun NotificationsScreenState.SystemPermissionCard() {
    val reminders = reminders ?: return
    val context = LocalContext.current
    val access = rememberReminderAccess(reminders)
    // The answer of the question comes without leaving the app, so the card asks once more.
    var isRefused by remember { mutableStateOf(false) }
    val fix = rememberReminderFix(reminders, onAnswer = { isRefused = !it })
    val status = when {
        access.showsNotifications -> NotificationsSystemStatus.authorized
        reminders.asksForNotifications && !isRefused -> NotificationsSystemStatus.notDetermined
        else -> NotificationsSystemStatus.denied
    }
    HLCard(localizedString("Device permission")) {
        HLRow(
            title = status.title,
            detail = status.subtitle,
            leading = { Image(status.symbol, foregroundStyle = if (status == NotificationsSystemStatus.authorized) HLText.primary else HLText.secondary) },
        )
        when (status) {
            NotificationsSystemStatus.notDetermined -> HLSettingsActionRow(
                localizedString("Enable notifications"), HLSettingsActionRow.Presents.confirm,
                Modifier.testTag("notifications.systemPermission.request"), icon = "bell.fill",
            ) { fix(ReminderAccess.Obstacle.notificationsOff) }
            NotificationsSystemStatus.denied -> HLSettingsActionRow(
                localizedString("Enable in Settings"), HLSettingsActionRow.Presents.external,
                Modifier.testTag("notifications.systemPermission.openSettings"), icon = "gear",
            ) { context.startActivity(reminders.notificationSettings()) }
            NotificationsSystemStatus.authorized -> {
                val obstacle = access.obstacle
                if (obstacle != null) {
                    HLSettingsActionRow(
                        obstacle.wayOut, HLSettingsActionRow.Presents.external, Modifier.testTag("notifications.reminders.fix"),
                        icon = "clock", subtitle = obstacle.text,
                    ) { fix(obstacle) }
                }
            }
        }
    }
}

/** The question in the evening, and its hour. */
@Composable
internal fun NotificationsScreenState.MoodReminderCard() {
    val isOn = settingsStore.profile?.moodReminderEnabled ?: false
    HLCard(localizedString("Mood reminder")) {
        HLSettingsToggleRow(
            localizedString("Daily reminder"), description = null, isOn = isOn,
            onChange = {
                Task {
                    moodReminderInFlight = true
                    try {
                        settingsStore.updateMoodReminderEnabled(it)
                    } finally {
                        moodReminderInFlight = false
                    }
                }
            },
            isBusy = moodReminderInFlight, isEnabled = !moodReminderInFlight, accessibilityID = "NotificationsScreen.moodReminderToggle",
        )
        if (isOn) {
            // It rings by the clock of the phone, so that is the clock it is set by.
            val zone = HLClock.deviceZone()
            val title = localizedString("Reminder time")
            DatePicker(
                HLClock.now().atZone(zone).toLocalDate().atTime(store.moodReminderHour, 0).atZone(zone).toInstant(),
                { Task { store.setMoodReminderHour(it.atZone(zone).hour) } },
                Modifier.heightIn(min = HLLayout.rowMinHeight).testTag("NotificationsScreen.moodReminderTime"),
                displayedComponents = setOf(DatePickerComponent.hourAndMinute), zone = zone, spokenLabel = title,
            ) { HLRowTitle(title) }
        }
    }
}

/** One span for every "remind me later". Only where the server keeps it. */
@Composable
internal fun NotificationsScreenState.SnoozeCard() {
    val minutes = store.snoozeMinutes ?: return
    HLCard(localizedString("med.snooze.settings.title"), footer = localizedString("med.snooze.settings.footer")) {
        HLFormPicker(
            localizedString("med.snooze.settings.label"), minutes,
            onSelect = { Task { store.setSnoozeMinutes(it) } },
            options = snoozeChoices(including = minutes),
            modifier = Modifier.testTag("NotificationsScreen.snoozeMinutes"),
        ) { snoozeMinutesLabel(it) }
    }
}

/** The spans to choose from, and the account's own when the web set another. */
internal fun snoozeChoices(including: Int): List<Int> = (MedicationSnooze.choices + including).distinct().sorted()

internal fun snoozeMinutesLabel(minutes: Int): String = localized("med.snooze.settings.minutes", minutes)

/** From how many days of supply on the app warns. */
@Composable
internal fun NotificationsScreenState.LowStockCard() {
    val days = store.lowStockRunwayDays
    fun save(value: Int?) = Task {
        lowStockInFlight = true
        try {
            store.setLowStockRunwayDays(value)
        } finally {
            lowStockInFlight = false
        }
    }
    HLCard(localizedString("med.lowstock.title")) {
        HLSettingsToggleRow(
            localizedString("med.lowstock.toggle.label"), description = null, isOn = days != null,
            onChange = { save(if (it) lowStockDaysSelection else null) },
            isBusy = lowStockInFlight, isEnabled = !lowStockInFlight, accessibilityID = "NotificationsScreen.lowStockToggle",
        )
        if (days != null) {
            Stepper(
                days, medicationLowStockRunwayMin..medicationLowStockRunwayMax,
                onChange = {
                    lowStockDaysSelection = it
                    if (!lowStockInFlight) save(it)
                },
                Modifier.heightIn(min = HLLayout.rowMinHeight).testTag("NotificationsScreen.lowStockThreshold"),
            ) {
                Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(HLSpace.sm), Alignment.CenterVertically) {
                    HLRowTitle(localizedString("med.lowstock.threshold.label"), Modifier.weight(1f))
                    Text(localizedString("med.lowstock.threshold.value", days), font = Font.hlSubhead.monospacedDigit(), foregroundStyle = HLText.secondary)
                }
            }
        }
    }
}

/** What somebody can read on the phone without unlocking it. A choice for this phone. */
@Composable
internal fun NotificationsScreenState.LockScreenPrivacyCard() = HLCard(
    localizedString("notif.lockscreen.privacy.title"), footer = localizedString("notif.lockscreen.hideName.footer"),
) {
    HLSettingsToggleRow(
        localizedString("notif.lockscreen.hideName.label"), description = null, isOn = hideMedicationNameOnLockScreen,
        onChange = {
            hideMedicationNameOnLockScreen = it
            LockScreenPrivacy.setHideMedicationName(it)
            applyLockScreenPrivacyChange()
        },
        accessibilityID = "NotificationsScreen.hideMedicationNameToggle",
    )
    HLSettingsToggleRow(
        localizedString("notif.privacy.hideContent.label"), description = localizedString("notif.privacy.hideContent.description"), isOn = hideNotificationContent,
        onChange = {
            hideNotificationContent = it
            NotificationContentPrivacy.set(it)
            applyLockScreenPrivacyChange()
        },
        accessibilityID = "NotificationsScreen.hideNotificationContentToggle",
    )
}

/** A name is read when a notification appears. What stands in the shade already is said anew. */
private fun NotificationsScreenState.applyLockScreenPrivacyChange() {
    Task { reminders?.wordingChanged() }
}

/** Says that a reading that was just recorded is out of its range. A choice for this phone, off by default. */
@Composable
internal fun NotificationsScreenState.OutOfRangeNudgeCard() = HLCard(localizedString("threshold.nudge.settings.title")) {
    HLSettingsToggleRow(
        localizedString("threshold.nudge.settings.label"), description = null, isOn = outOfRangeNudgeEnabled,
        onChange = {
            outOfRangeNudgeEnabled = it
            ThresholdNudgePrefStore.setEnabled(it)
        },
        accessibilityID = "NotificationsScreen.outOfRangeNudgeToggle",
    )
    // Read before somebody turns it on: where the ranges come from, and that this is no advice.
    Text(localizedString("threshold.nudge.settings.disclaimer"), HLTextRole.note, Modifier.fillMaxWidth().testTag("NotificationsScreen.outOfRangeNudgeDisclaimer"))
}

/** Whether what the server sends may carry figures. Only where it knows the setting. */
@Composable
internal fun NotificationsScreenState.NotificationContentCard() {
    val detailed = store.notificationContentDetailed ?: return
    HLCard(localizedString("notifications.content.title"), layout = HLCardLayout.rows) {
        HLSettingsToggleRow(
            localizedString("notifications.content.toggle"), description = localizedString("notifications.content.footer"), isOn = detailed,
            onChange = { Task { store.setNotificationContentDetailed(it) } }, accessibilityID = "NotificationsScreen.contentDetailToggle",
        )
    }
}

// inlined: moodReminderTimeBinding, moodReminderHourSelection: the store keeps the hour the moment it is chosen
// omitted: measurementReminderCard, measurementReminderInFlight: silences the push of the iPhone; the list of the check-ups is in the browser
// inlined: requestSystemAuthorization: rememberReminderFix asks the system
// inlined: hlText: HLRow draws the two lines
// inlined: HLSpace.xxs 0 of 1, role rowSubtitle 0 of 1, font hlSubhead 1 of 2: HLRow draws the state and the line under it
