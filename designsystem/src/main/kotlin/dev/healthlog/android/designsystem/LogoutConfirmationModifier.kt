package dev.healthlog.android.designsystem

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.healthlog.android.util.Task
import kotlinx.coroutines.Job

/**
 * Where a sign-out has got to between the tap and the end. The question goes
 * from the screen before its answer runs, so "it went away" is not "no":
 * [Stage.dismissed] still takes an answer. From [Stage.idle] nothing can sign
 * out, and from [Stage.signingOut] nothing can do it twice.
 */
class LogoutConfirmationState {
    enum class Stage { idle, asking, dismissed, signingOut }

    var stage by mutableStateOf(Stage.idle)
        private set

    val isAsking: Boolean
        get() = stage == Stage.asking
    val isSigningOut: Boolean
        get() = stage == Stage.signingOut

    fun request() {
        if (stage == Stage.idle || stage == Stage.dismissed) stage = Stage.asking
    }

    fun dialogWasLowered() {
        if (stage == Stage.asking) stage = Stage.dismissed
    }

    fun cancel() {
        if (stage == Stage.asking || stage == Stage.dismissed) stage = Stage.idle
    }

    /** True once for each question. */
    fun beginConfirmedLogout(): Boolean {
        if (stage != Stage.asking && stage != Stage.dismissed) return false
        stage = Stage.signingOut
        return true
    }

    fun finish() {
        stage = Stage.idle
    }
}

/** The one question before every sign-out. */
object LogoutConfirmation {
    /** Why the session ends: for good, or to start a new one right away. Both run the same sign-out. */
    enum class Reason { signOut, signInAgain }

    @Composable
    fun title(reason: Reason = Reason.signOut): String = localizedString(if (reason == Reason.signOut) "Sign out?" else "session.renew.title")

    @Composable
    fun message(reason: Reason = Reason.signOut): String =
        localizedString(if (reason == Reason.signOut) "You will need to sign in again with your HealthLog account afterwards." else "session.renew.message")

    @Composable
    fun confirmTitle(reason: Reason = Reason.signOut): String = localizedString(if (reason == Reason.signOut) "Sign out" else "session.renew.confirm")
    val cancelTitle: String
        @Composable get() = localizedString("Cancel")

    const val confirmButtonIdentifier = "logout.confirm.signOut"
    const val cancelButtonIdentifier = "logout.confirm.cancel"

    /** Null when nothing was asked, or it was answered already. */
    fun confirm(state: LogoutConfirmationState, perform: suspend () -> Unit): Job? {
        if (!state.beginConfirmedLogout()) return null
        return Task {
            perform()
            state.finish()
        }
    }
}

/** `.hlLogoutConfirmation(_:perform:)`: the caller keeps the state and the sign-out, this adds the question. */
@Composable
fun HlLogoutConfirmation(state: LogoutConfirmationState, reason: LogoutConfirmation.Reason = LogoutConfirmation.Reason.signOut, perform: suspend () -> Unit) = HlConfirmDestructive(
    title = LogoutConfirmation.title(reason),
    isPresented = state.isAsking,
    onDismiss = state::dialogWasLowered,
    confirm = LogoutConfirmation.confirmTitle(reason),
    message = LogoutConfirmation.message(reason),
    confirmIdentifier = LogoutConfirmation.confirmButtonIdentifier,
    cancel = LogoutConfirmation.cancelTitle,
    cancelIdentifier = LogoutConfirmation.cancelButtonIdentifier,
    onCancel = state::cancel,
    action = { LogoutConfirmation.confirm(state, perform) },
)

// omitted: logout: the composable above, it wraps nothing
// inlined: LogoutConfirmationModifier: the composable above, it wraps nothing
