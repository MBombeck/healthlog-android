package dev.healthlog.android.screens.notifications

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.lifecycle.compose.LifecycleResumeEffect
import dev.healthlog.android.designsystem.HLButton
import dev.healthlog.android.designsystem.HLCard
import dev.healthlog.android.designsystem.HLIconTextRow
import dev.healthlog.android.designsystem.HLSpace
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.models.MedicationReminderDeliveryPolicy
import dev.healthlog.android.models.ReminderAccess
import dev.healthlog.android.stores.AppContainer
import dev.healthlog.android.stores.LocalReminders
import dev.healthlog.android.util.Task
import dev.healthlog.android.util.UserDefaults

/** What the phone allows right now. Read again whenever the app comes back, since the way out mostly leads through the settings of the system. */
@Composable
fun rememberReminderAccess(reminders: LocalReminders): ReminderAccess {
    var access by remember(reminders) { mutableStateOf(reminders.access()) }
    LifecycleResumeEffect(reminders) {
        val now = reminders.access()
        if (now != access) {
            access = now
            Task { reminders.accessChanged() }
        }
        onPauseOrDispose {}
    }
    return access
}

/**
 * Leads out of an obstacle: the question of the system where it still asks,
 * else its page. It asks twice in the life of an app and is silent after that.
 */
@Composable
fun rememberReminderFix(reminders: LocalReminders, onAnswer: (Boolean) -> Unit = {}): (ReminderAccess.Obstacle) -> Unit {
    val context = LocalContext.current
    val activity = LocalActivity.current
    val question = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        Task { reminders.accessChanged() }
        onAnswer(granted)
    }
    return { obstacle ->
        val asked = UserDefaults.standard.bool(forKey = askedForNotificationsKey)
        val mayAsk = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && obstacle == ReminderAccess.Obstacle.notificationsOff &&
            context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED &&
            (!asked || activity?.shouldShowRequestPermissionRationale(Manifest.permission.POST_NOTIFICATIONS) == true)
        if (mayAsk) {
            UserDefaults.standard.set(true, forKey = askedForNotificationsKey)
            question.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            fun open(page: Intent) = context.startActivity(page.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            try {
                open(reminders.fix(obstacle))
            } catch (_: ActivityNotFoundException) {
                // Some phones leave a page out. The one for the notifications of an app is always there.
                open(reminders.notificationSettings())
            }
        }
    }
}

const val askedForNotificationsKey = "hl.reminders.askedForNotifications"

/**
 * On the page of the medications: what keeps the reminders from coming, one
 * thing at a time, with the one button that settles it. Nothing stands here
 * while they come, or while there is nothing to remind of.
 */
@Composable
fun ReminderAccessNotice(container: AppContainer) {
    val reminders = container.localReminders?.reminders ?: return
    val access = rememberReminderAccess(reminders)
    val fix = rememberReminderFix(reminders)
    if (container.medicationsStore.medications.none(MedicationReminderDeliveryPolicy::hasReminderTimes)) return
    val obstacle = access.obstacle ?: return
    ObstacleCard(obstacle, onFix = { fix(obstacle) })
}

@Composable
internal fun ObstacleCard(obstacle: ReminderAccess.Obstacle, onFix: () -> Unit) = HLCard(modifier = Modifier.testTag("medications.reminders.obstacle")) {
    Column(verticalArrangement = Arrangement.spacedBy(HLSpace.sm)) {
        HLIconTextRow(if (obstacle == ReminderAccess.Obstacle.notOnTime) "clock" else "bell.slash", obstacle.text)
        HLButton(obstacle.wayOut, Modifier.testTag("medications.reminders.fix"), variant = HLButton.Variant.secondary, action = onFix)
    }
}

internal val ReminderAccess.Obstacle.text: String
    @Composable get() = when (this) {
        ReminderAccess.Obstacle.notificationsOff -> localizedString("android.reminders.obstacle.notifications")
        ReminderAccess.Obstacle.dosesOff -> localizedString("android.reminders.obstacle.doses")
        ReminderAccess.Obstacle.batteryRestricted -> localizedString("android.reminders.obstacle.battery")
        ReminderAccess.Obstacle.criticalSilent -> localizedString("android.reminders.obstacle.criticalSilent")
        ReminderAccess.Obstacle.notOnTime -> localizedString("android.reminders.obstacle.onTime")
    }

internal val ReminderAccess.Obstacle.wayOut: String
    @Composable get() = when (this) {
        ReminderAccess.Obstacle.notificationsOff, ReminderAccess.Obstacle.notOnTime -> localizedString("onboarding.notifications.allow")
        ReminderAccess.Obstacle.dosesOff, ReminderAccess.Obstacle.batteryRestricted, ReminderAccess.Obstacle.criticalSilent -> localizedString("onboarding.permission.openSettings")
    }
