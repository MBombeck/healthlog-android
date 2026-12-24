package dev.healthlog.android.screens.onboarding

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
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

/**
 * Says what notifications are for before the system asks. On iOS a step of the
 * setup; here it comes with the first medication that reminds, because Android
 * asks twice at most and somebody without a medication has no reason to agree.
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
// omitted: appeared, entranceOffset, entranceAnimation, spring 0.3/0.85: the sheet it stands in moves by itself
// omitted: permission, OnboardingPermissionRequest, settle, request, answerAffordances, isRequesting: the caller asks and hands the answer in, see ReminderPermissionFlow
// omitted: onboarding_permission_notifications_failed, onboarding.notifications.retry, arrow.clockwise: the question of Android cannot fail
// omitted: openSystemSettings: the caller opens the page
