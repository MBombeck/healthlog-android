package dev.healthlog.android.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.EaseInOut
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.IntOffset
import dev.healthlog.android.designsystem.hlAnimation
import dev.healthlog.android.designsystem.localizedString

object HealthKitConnectBanner {
    const val kind = "apple_health"

    /** The key of the line. */
    fun line(isDeclined: Boolean, hasFailed: Boolean): String = when {
        isDeclined -> "healthkit.notice.denied"
        hasFailed -> "onboarding.permission.healthKit.failed"
        else -> "healthkit.notice.connect"
    }

    /** The dialog does not come again after a no; the way leads to the settings then. */
    fun actionKey(isDeclined: Boolean): String = if (isDeclined) "daily.action.open" else "daily.action.reconnectShort"
}

/**
 * The invitation on the start page for whoever said "Later" in the setup, drawn
 * as the one notice of that page. A swipe lets it rest for a day. After a no it
 * says so, and the button leads to the way that is left; a try that came to
 * nothing is said too.
 */
@Composable
fun HealthKitConnectBanner(isShown: Boolean, isRequesting: Boolean, isDeclined: Boolean, hasFailed: Boolean, onConnect: () -> Unit, onDismiss: () -> Unit) {
    val alpha = hlAnimation<Float>(tween(250, easing = EaseInOut))
    val offset = hlAnimation<IntOffset>(tween(250, easing = EaseInOut))
    AnimatedVisibility(isShown, enter = fadeIn(alpha) + slideInVertically(offset) { -it }, exit = fadeOut(alpha) + slideOutVertically(offset) { -it }) {
        HomeNoticeCard(
            notice(
                HealthKitConnectBanner.kind,
                title = localizedString("Apple Health not connected"),
                line = localizedString(HealthKitConnectBanner.line(isDeclined, hasFailed)),
                actionKey = HealthKitConnectBanner.actionKey(isDeclined),
            ),
            isPending = isRequesting,
            onHide = onDismiss,
            onAction = onConnect,
        )
    }
}

// inlined: ask, transition: the card above
// omitted: partiallyGranted: Health Connect says what it allows, and the page in the settings names the group that gets nothing
// inlined: denied: isDeclined
