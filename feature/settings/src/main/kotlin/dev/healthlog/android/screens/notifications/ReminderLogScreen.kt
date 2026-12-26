package dev.healthlog.android.screens.notifications

import android.content.Intent
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import dev.healthlog.android.cache.ReminderLog
import dev.healthlog.android.designsystem.HLButton
import dev.healthlog.android.designsystem.HLCard
import dev.healthlog.android.designsystem.HLDateFormat
import dev.healthlog.android.designsystem.HLEmptyNote
import dev.healthlog.android.designsystem.HLFactRow
import dev.healthlog.android.designsystem.HLNavigationPage
import dev.healthlog.android.designsystem.HLPage
import dev.healthlog.android.designsystem.HLRow
import dev.healthlog.android.designsystem.HLRowStatus
import dev.healthlog.android.designsystem.HLTimeFormat
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.stores.AppContainer
import dev.healthlog.android.util.Calendar
import dev.healthlog.android.util.HLClock
import dev.healthlog.android.util.Task
import dev.healthlog.android.util.UserDefaults
import dev.healthlog.android.util.rounded
import java.time.Instant

/**
 * When each reminder was due and when it came. Whether a phone rings on time
 * shows over days and on that phone alone, so whoever has one can look and
 * pass the log on. It names no medication.
 */
@Composable
fun ReminderLogScreen(container: AppContainer, onBack: () -> Unit) = HLNavigationPage(onBack, title = localizedString("android.reminders.log.title")) {
    val reminders = container.localReminders?.reminders
    val context = LocalContext.current
    var entries by remember { mutableStateOf(emptyList<ReminderLog.Entry>()) }
    var next by remember { mutableStateOf<Instant?>(null) }
    LaunchedEffect(reminders) {
        entries = reminders?.logEntries().orEmpty().asReversed()
        next = reminders?.next()
    }
    HLPage {
        HLCard(footer = localizedString("android.reminders.log.footer")) {
            HLFactRow(localizedString("android.reminders.log.next"), next?.let { moment(it) } ?: localizedString("med.card.schedule.value.unset"))
            if (entries.isNotEmpty()) {
                HLButton(localizedString("android.reminders.log.share"), Modifier.testTag("reminders.log.share"), systemImage = "square.and.arrow.up", variant = HLButton.Variant.secondary) {
                    Task {
                        val text = reminders?.logText() ?: return@Task
                        context.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text), null))
                    }
                }
            }
        }
        HLCard(modifier = Modifier.testTag("reminders.log.entries")) {
            if (entries.isEmpty()) HLEmptyNote(localizedString("android.reminders.log.empty"))
            for (entry in entries) HLRow(title = moment(entry.planned), detail = result(entry), status = HLRowStatus(deviation(entry)).takeIf { entry.outcome == ReminderLog.Outcome.shown })
        }
    }
}

/** On the clock of this phone: that is the one it rings by. */
private fun moment(at: Instant): String {
    val zone = HLClock.deviceZone()
    return "${HLDateFormat.dayMonth(at, calendar = Calendar(zone))}, ${HLTimeFormat.shortTime(at, HLTimeFormat.current(UserDefaults.standard).formattingLocale, zone)}"
}

/** "+3 s", "+12 min". */
@Composable
private fun deviation(entry: ReminderLog.Entry): String {
    val seconds = entry.deviation.rounded().toLong()
    return if (seconds < 120) localizedString("android.reminders.log.seconds", seconds) else localizedString("android.reminders.log.minutes", seconds / 60)
}

@Composable
private fun result(entry: ReminderLog.Entry): String = when (entry.outcome) {
    ReminderLog.Outcome.shown -> localizedString(if (entry.way == ReminderLog.Way.inexact) "android.reminders.log.shownInexact" else "android.reminders.log.shown")
    ReminderLog.Outcome.shownLocked -> localizedString("android.reminders.log.shownLocked")
    ReminderLog.Outcome.settled -> localizedString("android.reminders.log.settled")
    ReminderLog.Outcome.missed -> localizedString("android.reminders.log.missed")
    ReminderLog.Outcome.blocked -> localizedString("android.reminders.log.blocked")
}
