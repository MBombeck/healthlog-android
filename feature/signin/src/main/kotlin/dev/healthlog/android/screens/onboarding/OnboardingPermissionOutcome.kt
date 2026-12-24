package dev.healthlog.android.screens.onboarding

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextAlign
import dev.healthlog.android.designsystem.Font
import dev.healthlog.android.designsystem.HLColor
import dev.healthlog.android.designsystem.Text

/** What the question about a permission ended with. A "no" is the person's own and needs a way to change it. */
enum class OnboardingPermissionOutcome {
    /** Not asked yet. */
    idle,
    granted,
    declined,
    ;

    companion object {
        fun notifications(granted: Boolean): OnboardingPermissionOutcome = if (granted) OnboardingPermissionOutcome.granted else declined
    }
}

/** What a "no" leaves on the page. */
@Composable
fun OnboardingPermissionNotice(outcome: OnboardingPermissionOutcome, identifier: String, declined: String) {
    if (outcome != OnboardingPermissionOutcome.declined) return
    Text(declined, Modifier.testTag(identifier), Font.hlCaption, HLColor.statusBad, multilineTextAlignment = TextAlign.Center)
}

// omitted: failed: the question of Android always comes back with an answer
// omitted: healthKit: with Health Connect
// omitted: uiTestOverride, -uitest-permission-outcome: a test hands the answer in
// omitted: OnboardingPermissionRequest, begin, settle, invalidate, isRequesting, generation, advancesWithoutTheUser, needsAnAnswer: the system shows one question at a time and hands the answer to the page that asked
