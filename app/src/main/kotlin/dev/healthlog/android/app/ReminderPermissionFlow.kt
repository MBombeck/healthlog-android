package dev.healthlog.android.app

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import dev.healthlog.android.designsystem.Sheet
import dev.healthlog.android.models.MedicationReminderDeliveryPolicy
import dev.healthlog.android.models.ReminderAccess
import dev.healthlog.android.screens.notifications.rememberReminderAccess
import dev.healthlog.android.screens.notifications.rememberReminderFix
import dev.healthlog.android.screens.onboarding.NotificationsPermissionStep
import dev.healthlog.android.screens.onboarding.OnTimePermissionStep
import dev.healthlog.android.screens.onboarding.OnboardingPermissionOutcome
import dev.healthlog.android.stores.AppContainer
import dev.healthlog.android.util.UserDefaults

/**
 * Asks for what a reminder needs, once each and only when there is one: first
 * notifications, and once those are allowed the right to ring on time. Nothing
 * is asked at the start. Whoever says "later" is not asked again; the page of
 * the medications then says what is missing.
 */
object ReminderPermissionFlow {
    enum class Step { notifications, onTime }

    fun step(hasReminders: Boolean, access: ReminderAccess, asksForNotifications: Boolean, answered: Set<Step>): Step? = when {
        !hasReminders -> null
        !access.showsNotifications -> Step.notifications.takeIf { asksForNotifications && it !in answered }
        !access.ringsOnTime -> Step.onTime.takeIf { it !in answered }
        else -> null
    }

    internal fun answered(defaults: UserDefaults): Set<Step> = Step.entries.filter { defaults.bool(forKey = key(it)) }.toSet()

    internal fun answer(step: Step, defaults: UserDefaults) = defaults.set(true, forKey = key(step))

    private fun key(step: Step): String = "hl.reminders.answered.${step.name}"
}

@Composable
fun ReminderPermissionFlow(container: AppContainer) {
    val reminders = container.localReminders?.reminders ?: return
    val context = LocalContext.current
    val access = rememberReminderAccess(reminders)
    var answered by remember { mutableStateOf(ReminderPermissionFlow.answered(container.defaults)) }
    var outcome by remember { mutableStateOf(OnboardingPermissionOutcome.idle) }
    fun answer(step: ReminderPermissionFlow.Step) {
        ReminderPermissionFlow.answer(step, container.defaults)
        answered = answered + step
    }
    val fix = rememberReminderFix(reminders, onAnswer = { outcome = OnboardingPermissionOutcome.notifications(granted = it) })
    val step = ReminderPermissionFlow.step(
        hasReminders = container.medicationsStore.medications.any(MedicationReminderDeliveryPolicy::hasReminderTimes),
        access = access,
        // A "no" stays on the page until somebody has read what it means.
        asksForNotifications = reminders.asksForNotifications || outcome == OnboardingPermissionOutcome.declined,
        answered = answered,
    )
    Sheet(step, onDismiss = { step?.let(::answer) }) { shown ->
        when (shown) {
            ReminderPermissionFlow.Step.notifications -> NotificationsPermissionStep(
                outcome,
                onAllow = { fix(ReminderAccess.Obstacle.notificationsOff) },
                onOpenSettings = { context.startActivity(reminders.notificationSettings()) },
                onNext = { answer(shown) },
                onSkip = { answer(shown) },
            )
            ReminderPermissionFlow.Step.onTime -> OnTimePermissionStep(
                onAllow = {
                    answer(shown)
                    fix(ReminderAccess.Obstacle.notOnTime)
                },
                onSkip = { answer(shown) },
            )
        }
    }
}
