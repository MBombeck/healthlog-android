package dev.healthlog.android.screens.onboarding

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import dev.healthlog.android.designsystem.Font
import dev.healthlog.android.designsystem.HLButton
import dev.healthlog.android.designsystem.HLCard
import dev.healthlog.android.designsystem.HLIconSize
import dev.healthlog.android.designsystem.HLLinkButton
import dev.healthlog.android.designsystem.HLSheetSize
import dev.healthlog.android.designsystem.HLSpace
import dev.healthlog.android.designsystem.HLText
import dev.healthlog.android.designsystem.HlSheetPresentation
import dev.healthlog.android.designsystem.Image
import dev.healthlog.android.designsystem.LocalDynamicTypeSize
import dev.healthlog.android.designsystem.Text
import dev.healthlog.android.designsystem.hlScreenBackground
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.util.Task

/**
 * Says what notifications are for before the system asks, as a sheet. Whoever
 * said "Later" in the setup sees it with the next medication that reminds:
 * then there is a reason to agree.
 */
@Composable
fun NotificationsPermissionStep(outcome: OnboardingPermissionOutcome, onAllow: () -> Unit, onOpenSettings: () -> Unit, onNext: () -> Unit, onSkip: () -> Unit) = PermissionPage(
    icon = "bell.badge.fill",
    title = localizedString("Enable reminders"),
    isTall = outcome == OnboardingPermissionOutcome.declined,
    text = localizedString("HealthLog can remind you of your medications and alert you when a value looks off. You can change this in Settings at any time."),
    explain = {
        OnboardingExplainRow("pills.fill", localizedString("onboarding.notifications.medReminder.title"), localizedString("onboarding.notifications.medReminder.subtitle"))
    },
) {
    OnboardingPermissionNotice(outcome, "onboarding.notifications.denied", declined = localizedString("onboarding.permission.notifications.declined"))
    if (outcome == OnboardingPermissionOutcome.declined) {
        HLButton(
            localizedString("onboarding.permission.openSettings"), Modifier.testTag("onboarding.notifications.openSettings"), systemImage = "gear",
            variant = HLButton.Variant.secondary, size = HLButton.Size.large, action = onOpenSettings,
        )
        HLButton(localizedString("Continue"), Modifier.testTag("onboarding.notifications.continue"), size = HLButton.Size.large, action = onNext)
    } else {
        HLButton(
            localizedString("onboarding.notifications.allow"), Modifier.testTag("onboarding.notifications.allow"), systemImage = "bell.fill",
            size = HLButton.Size.large, action = onAllow,
        )
    }
    HLLinkButton(localizedString("Later"), Modifier.testTag("onboarding.notifications.skip"), action = onSkip)
}

/**
 * The same as a step of the setup, where iOS has it: after the page of Health
 * Connect. A yes moves on by itself; when a reminder needs a second right to be
 * on time, that question follows at once, on the same step.
 */
@Composable
internal fun NotificationsPermissionStep(permissions: OnboardingPermissions, onNext: () -> Unit, onSkip: () -> Unit) {
    val permission = remember { OnboardingPermissionRequest() }
    var asksOnTime by rememberSaveable { mutableStateOf(false) }
    DisposableEffect(permission) { onDispose { permission.invalidate() } }
    fun request() {
        val token = permission.begin() ?: return
        Task {
            val granted = permissions.requestNotifications()
            if (!permission.settle(OnboardingPermissionOutcome.notifications(granted = granted), token) || !permission.advancesWithoutTheUser) return@Task
            if (permissions.owesOnTime) asksOnTime = true else onNext()
        }
    }
    if (asksOnTime) {
        SetupPermissionPage(
            icon = "clock",
            title = localizedString("android.reminders.onTime.title"),
            text = localizedString("android.reminders.onTime.text"),
        ) {
            HLButton(localizedString("onboarding.notifications.allow"), Modifier.testTag("onboarding.onTime.allow"), size = HLButton.Size.large) {
                permissions.requestOnTime()
                onNext()
            }
            HLLinkButton(localizedString("Later"), Modifier.testTag("onboarding.onTime.skip")) {
                permissions.skipOnTime()
                onNext()
            }
        }
        return
    }
    SetupPermissionPage(
        icon = "bell.badge.fill",
        title = localizedString("Enable reminders"),
        text = localizedString("HealthLog can remind you of your medications and alert you when a value looks off. You can change this in Settings at any time."),
        explain = {
            OnboardingExplainRow("pills.fill", localizedString("onboarding.notifications.medReminder.title"), localizedString("onboarding.notifications.medReminder.subtitle"))
        },
    ) {
        OnboardingPermissionNotice(permission.outcome, "onboarding.notifications.denied", declined = localizedString("onboarding.permission.notifications.declined"))
        if (permission.outcome == OnboardingPermissionOutcome.declined) {
            HLButton(
                localizedString("onboarding.permission.openSettings"), Modifier.testTag("onboarding.notifications.openSettings"), systemImage = "gear",
                variant = HLButton.Variant.secondary, size = HLButton.Size.large, action = permissions::openNotificationSettings,
            )
            HLButton(localizedString("Continue"), Modifier.testTag("onboarding.notifications.continue"), size = HLButton.Size.large, action = onNext)
        } else {
            HLButton(
                localizedString("onboarding.notifications.allow"), Modifier.testTag("onboarding.notifications.allow"), systemImage = "bell.fill",
                size = HLButton.Size.large, isLoading = permission.isRequesting, action = ::request,
            )
        }
        HLLinkButton(localizedString("Later"), Modifier.testTag("onboarding.notifications.skip")) {
            permissions.skipNotifications()
            onSkip()
        }
    }
}

/** `Spacer` above and below: the words stand in the middle of the page, the answers at its end. In large type the words scroll and the answers stay. */
@Composable
private fun SetupPermissionPage(icon: String, title: String, text: String, explain: (@Composable () -> Unit)? = null, answers: @Composable () -> Unit) =
    Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.navigationBars)) {
        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
            val height = maxHeight
            Column(
                Modifier.verticalScroll(rememberScrollState()).heightIn(min = height).fillMaxWidth(),
                Arrangement.spacedBy(HLSpace.lg, Alignment.CenterVertically),
            ) {
                Column(Modifier.entrance(0).padding(horizontal = HLSpace.xl), Arrangement.spacedBy(HLSpace.md)) {
                    Image(icon, font = Font.hlIcon(HLIconSize.display), foregroundStyle = HLText.primary)
                    Text(title, font = Font.hlTitle1, foregroundStyle = HLText.primary)
                    Text(text, font = Font.hlBody, foregroundStyle = HLText.secondary)
                }
                if (explain != null) HLCard(modifier = Modifier.entrance(1).padding(horizontal = HLSpace.lg)) { explain() }
            }
        }
        Column(
            Modifier.fillMaxWidth().padding(start = HLSpace.xl, top = HLSpace.lg, end = HLSpace.xl, bottom = HLSpace.xxxl),
            Arrangement.spacedBy(HLSpace.sm), Alignment.CenterHorizontally,
        ) { answers() }
    }

/** Why a reminder needs a second right on Android. Has no counterpart on iOS, where every notification may be on time. */
@Composable
fun OnTimePermissionStep(onAllow: () -> Unit, onSkip: () -> Unit) = PermissionPage(
    icon = "clock",
    title = localizedString("android.reminders.onTime.title"),
    text = localizedString("android.reminders.onTime.text"),
) {
    HLButton(localizedString("onboarding.notifications.allow"), Modifier.testTag("onboarding.onTime.allow"), size = HLButton.Size.large, action = onAllow)
    HLLinkButton(localizedString("Later"), Modifier.testTag("onboarding.onTime.skip"), action = onSkip)
}

@Composable
private fun PermissionPage(icon: String, title: String, text: String, isTall: Boolean = false, explain: (@Composable () -> Unit)? = null, answers: @Composable () -> Unit) {
    // Half the screen holds the words and one answer. With more of either, or in large type, the words would be cut.
    HlSheetPresentation(if (isTall || LocalDynamicTypeSize.current.isAccessibilitySize) HLSheetSize.Form else HLSheetSize.Standard)
    Column(Modifier.fillMaxSize().hlScreenBackground()) {
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(HLSpace.xl), Arrangement.spacedBy(HLSpace.lg)) {
            Column(verticalArrangement = Arrangement.spacedBy(HLSpace.md)) {
                Image(icon, font = Font.hlIcon(HLIconSize.display), foregroundStyle = HLText.primary)
                Text(title, font = Font.hlTitle1, foregroundStyle = HLText.primary)
                Text(text, font = Font.hlBody, foregroundStyle = HLText.secondary)
            }
            if (explain != null) HLCard { explain() }
        }
        Column(
            Modifier.padding(start = HLSpace.xl, top = HLSpace.lg, end = HLSpace.xl, bottom = HLSpace.xl), Arrangement.spacedBy(HLSpace.sm), Alignment.CenterHorizontally,
        ) { answers() }
    }
}

// omitted: onboarding_notifications_outofrange_title, onboarding_notifications_outofrange_subtitle, onboarding_notifications_records_title, onboarding_notifications_records_subtitle: this app says neither of the two yet
// omitted: appeared, entranceOffset, entranceAnimation, spring 0.3/0.85: entrance in WelcomeStep.kt; as a sheet it moves by itself
// inlined: settle, answerAffordances: in the step above
// omitted: onboarding_permission_notifications_failed, onboarding.notifications.retry, arrow.clockwise: the question of Android cannot fail
// omitted: openSystemSettings: the caller opens the page
