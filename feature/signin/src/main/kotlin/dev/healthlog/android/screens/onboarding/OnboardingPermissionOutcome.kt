package dev.healthlog.android.screens.onboarding

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextAlign
import dev.healthlog.android.designsystem.Font
import dev.healthlog.android.designsystem.HLColor
import dev.healthlog.android.designsystem.Text
import dev.healthlog.android.stores.HealthAccessRequest

/** What the question about a permission ended with. A "no" is the person's own and needs a way to change it, a failure is the app's and needs another try. */
enum class OnboardingPermissionOutcome {
    /** Not asked yet. */
    idle,
    granted,
    declined,

    /** No answer came. */
    failed,
    ;

    companion object {
        fun notifications(granted: Boolean): OnboardingPermissionOutcome = if (granted) OnboardingPermissionOutcome.granted else declined

        /** Health Connect says what it allows, iOS does not: there a "no" to everything looks like a yes. */
        fun healthKit(answer: HealthAccessRequest.Answer): OnboardingPermissionOutcome = when (answer) {
            HealthAccessRequest.Answer.granted -> granted
            HealthAccessRequest.Answer.declined -> declined
            HealthAccessRequest.Answer.failed -> failed
        }
    }
}

/**
 * One request at a time, and none that lands late. A second tap starts nothing,
 * and an answer for a page that was left, or for another account, is dropped.
 */
class OnboardingPermissionRequest {
    var outcome by mutableStateOf(OnboardingPermissionOutcome.idle)
        private set
    var isRequesting by mutableStateOf(false)
        private set
    private var generation = 0L

    /** The token that publishes the answer. Null while a request is under way. */
    fun begin(): Long? {
        if (isRequesting) return null
        isRequesting = true
        outcome = OnboardingPermissionOutcome.idle
        generation += 1
        return generation
    }

    /** False, and nothing changes, when the token is no longer the current one. */
    fun settle(answer: OnboardingPermissionOutcome, `for`: Long): Boolean {
        if (!isRequesting || `for` != generation) return false
        isRequesting = false
        outcome = answer
        return true
    }

    /** The page or the account went. Nothing under way may publish any more. */
    fun invalidate() {
        generation += 1
        isRequesting = false
        outcome = OnboardingPermissionOutcome.idle
    }

    /** Only a yes moves the setup on by itself. */
    val advancesWithoutTheUser: Boolean
        get() = outcome == OnboardingPermissionOutcome.granted

    /** The page keeps the person and says why. */
    val needsAnAnswer: Boolean
        get() = outcome == OnboardingPermissionOutcome.declined || outcome == OnboardingPermissionOutcome.failed
}

/** What a "no" or a failure leaves on the page. */
@Composable
fun OnboardingPermissionNotice(outcome: OnboardingPermissionOutcome, identifier: String, declined: String, failed: String? = null) {
    val message = when (outcome) {
        OnboardingPermissionOutcome.idle, OnboardingPermissionOutcome.granted -> null
        OnboardingPermissionOutcome.declined -> declined
        OnboardingPermissionOutcome.failed -> failed
    } ?: return
    Text(message, Modifier.testTag(identifier), Font.hlCaption, HLColor.statusBad, multilineTextAlignment = TextAlign.Center)
}

// omitted: uiTestOverride: a test answers in the place of the system, see OnboardingPermissions
