package dev.healthlog.android.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.EaseInOut
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.scale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import dev.healthlog.android.designsystem.Button
import dev.healthlog.android.designsystem.Font
import dev.healthlog.android.designsystem.HLAccent
import dev.healthlog.android.designsystem.HLCard
import dev.healthlog.android.designsystem.HLCardStyle
import dev.healthlog.android.designsystem.HLFlowLayout
import dev.healthlog.android.designsystem.HLIconSize
import dev.healthlog.android.designsystem.HLRadius
import dev.healthlog.android.designsystem.HLSpace
import dev.healthlog.android.designsystem.HLText
import dev.healthlog.android.designsystem.Image
import dev.healthlog.android.designsystem.ProgressView
import dev.healthlog.android.designsystem.RoundedRectangle
import dev.healthlog.android.designsystem.Text
import dev.healthlog.android.designsystem.hlAnimation
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.designsystem.opacity

object HealthKitConnectBanner {
    const val connectButtonIdentifier = "healthkitConnectBanner.connectButton"
    const val dismissButtonIdentifier = "healthkitConnectBanner.dismissButton"

    /** The key of the text. */
    fun subtitle(isDeclined: Boolean, hasFailed: Boolean): String = when {
        isDeclined -> "You declined Apple Health. Tap to allow it in iPhone Settings."
        hasFailed -> "onboarding.permission.healthKit.failed"
        else -> "HealthLog can't read your Apple Health data. Tap to connect."
    }
}

/**
 * The invitation on the start page for whoever said "Later" in the setup. "Not
 * now" lets it rest for a day. An invitation and no warning, so it has the
 * colour of the app. After a no it says so, and the button names the way that
 * is left; a try that came to nothing is said too.
 */
@Composable
fun HealthKitConnectBanner(isShown: Boolean, isRequesting: Boolean, isDeclined: Boolean, hasFailed: Boolean, onConnect: () -> Unit, onDismiss: () -> Unit) {
    val alpha = hlAnimation<Float>(tween(250, easing = EaseInOut))
    val offset = hlAnimation<IntOffset>(tween(250, easing = EaseInOut))
    AnimatedVisibility(isShown, enter = fadeIn(alpha) + slideInVertically(offset) { -it }, exit = fadeOut(alpha) + slideOutVertically(offset) { -it }) {
        HLCard(style = HLCardStyle.elevated) {
            Row(horizontalArrangement = Arrangement.spacedBy(HLSpace.md), verticalAlignment = Alignment.Top) {
                Box(Modifier.size(36.dp).background(HLAccent.userBrandTint.opacity(0.15), RoundedRectangle(HLRadius.sm)), Alignment.Center) {
                    Image("heart.fill", font = Font.hlIcon(HLIconSize.lg, Font.Weight.bold), foregroundStyle = HLAccent.userBrandTint)
                }
                Column(Modifier.weight(1f), Arrangement.spacedBy(HLSpace.xs)) {
                    Text(localizedString("Apple Health not connected"), Modifier.semantics { heading() }, Font.hlHeadline, HLText.primary)
                    Text(localizedString(HealthKitConnectBanner.subtitle(isDeclined, hasFailed)), font = Font.hlSubhead, foregroundStyle = HLText.secondary)
                    HLFlowLayout(Modifier.padding(top = HLSpace.xs)) {
                        Button(onConnect, Modifier.testTag(HealthKitConnectBanner.connectButtonIdentifier), enabled = !isRequesting) {
                            Row(horizontalArrangement = Arrangement.spacedBy(HLSpace.xs), verticalAlignment = Alignment.CenterVertically) {
                                // `.scaleEffect(0.7)`: drawn smaller, and as wide as before.
                                if (isRequesting) ProgressView(Modifier.scale(0.7f))
                                Text(localizedString(if (isDeclined) "Open settings" else "Connect"), font = Font.hlSubhead.weight(Font.Weight.semibold), foregroundStyle = HLAccent.userBrandTint)
                            }
                        }
                        Button(onDismiss, Modifier.testTag(HealthKitConnectBanner.dismissButtonIdentifier)) {
                            Text(localizedString("Not now"), font = Font.hlSubhead, foregroundStyle = HLText.tertiary)
                        }
                    }
                }
            }
        }
    }
}

// inlined: icon, title, connectButton, dismissButton, transition: the card above
// omitted: partiallyGranted: Health Connect says what it allows, and the page in the settings names the group that gets nothing
// inlined: denied, connectButtonLabel: isDeclined
// omitted: accessibilityHint, isButton: the two buttons are reached one after the other, the card is none itself
