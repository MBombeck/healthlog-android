package dev.healthlog.android.app

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import dev.healthlog.android.designsystem.Button
import dev.healthlog.android.designsystem.HLColor
import dev.healthlog.android.designsystem.HLHitTarget
import dev.healthlog.android.designsystem.HLIconSize
import dev.healthlog.android.designsystem.HLSpace
import dev.healthlog.android.designsystem.HLText
import dev.healthlog.android.designsystem.HLTextRole
import dev.healthlog.android.designsystem.Image
import dev.healthlog.android.designsystem.R
import dev.healthlog.android.designsystem.Text
import dev.healthlog.android.designsystem.font
import dev.healthlog.android.designsystem.localizedString

/** Swift: `LockOverlay`, whose two names the tests of iOS know. */
object LockOverlay {
    const val unlockButtonIdentifier = "lockOverlay.unlockButton"
    const val signOutButtonIdentifier = "lockOverlay.signOutButton"
}

object RootPrivacyShield {
    const val signOutSymbol = "rectangle.portrait.and.arrow.right"
    const val lockedIdentifier = "rootPrivacyShield.locked"

    /** Without a lock on the phone nobody can open this page. Then it says so and only offers the sign-out. */
    fun canUnlock(unavailabilityHint: String?): Boolean = unavailabilityHint.isNullOrEmpty()
}

/**
 * Stands in the place of the app while it is locked. The whole page opens it;
 * the sign-out is the way for someone who cannot.
 *
 * @param unavailabilityHint why the phone cannot ask, null while it can
 */
@Composable
fun RootPrivacyShield(unavailabilityHint: String?, onUnlock: () -> Unit, onSignOut: () -> Unit) = Box(
    Modifier.fillMaxSize().background(HLColor.background).testTag(RootPrivacyShield.lockedIdentifier),
) {
    HeartMarkView(Modifier.align(Alignment.Center))
    val footer = unavailabilityHint?.ifEmpty { null } ?: localizedString("privacyShield.tapToUnlock")
    UnlockSurface(isEnabled = RootPrivacyShield.canUnlock(unavailabilityHint), footer, onUnlock)
    SignOutButton(onSignOut, Modifier.align(Alignment.TopEnd).statusBarsPadding().padding(end = HLSpace.sm))
    // What is left between the heart and the lower edge. In the largest text the line scrolls there.
    val room = with(LocalDensity.current) { LocalWindowInfo.current.containerSize.height.toDp() } / 2 - HLIconSize.cover / 2 - HLSpace.xl - HLSpace.lg
    Text(
        footer, HLTextRole.note,
        Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(horizontal = HLSpace.xxl).padding(bottom = HLSpace.xl)
            .heightIn(max = room).verticalScroll(rememberScrollState()).fillMaxWidth().clearAndSetSemantics {},
        multilineTextAlignment = TextAlign.Center,
    )
}

@Composable
private fun UnlockSurface(isEnabled: Boolean, hint: String, onUnlock: () -> Unit) {
    val unlock = localizedString("privacyShield.unlock")
    Box(
        Modifier
            .fillMaxSize()
            .testTag(LockOverlay.unlockButtonIdentifier)
            // Nothing lights up under the finger: the page is the button.
            .clickable(remember { MutableInteractionSource() }, indication = null, enabled = isEnabled, role = Role.Button, onClick = onUnlock)
            .semantics { contentDescription = if (isEnabled) unlock else "$unlock. $hint" },
    )
}

@Composable
private fun SignOutButton(onSignOut: () -> Unit, modifier: Modifier) {
    val spoken = localizedString("Sign out")
    Button(onSignOut, modifier.size(HLHitTarget.minimum).testTag(LockOverlay.signOutButtonIdentifier).semantics { contentDescription = spoken }) {
        Image(RootPrivacyShield.signOutSymbol, font = HLTextRole.prose.font, foregroundStyle = HLText.secondary)
    }
}

/** The heart of the app, in the colour of the text. */
@Composable
fun HeartMarkView(modifier: Modifier = Modifier) = Image(
    painterResource(R.drawable.heart_mark), contentDescription = null, modifier.height(HLIconSize.cover), contentScale = ContentScale.Fit, colorFilter = ColorFilter.tint(HLText.primary),
)

// inlined: lockChrome, unlockSurface, footerText, unlockAction, signOutButton, footer, ShieldSurfaceButtonStyle: the parts above
// inlined: refreshUnavailabilityHint, checksDevice: AppLock asks the phone and hands the hint in
// omitted: RootPrivacyShieldReason, inactive, biometricLocked, RootPrivacyShieldPolicy, RootPrivacyComposition, resolve, protected, unprotected, reason: the app is locked or it is not; what the overview of the running apps shows is up to MainActivity
// omitted: PrivacyCoverPolicy, Idiom, Phase, covers: MainActivity marks the window as secret
// omitted: opaqueSubstrate, colorScheme: the colour of the page is opaque
// omitted: shotArgument, shotReason, assetName: pictures come from tests here
// inlined: resolution, shield, t_healthlog_2e40: LockedContent draws the page or the app
// omitted: Resolution, pad, phone: see PrivacyCoverPolicy
// inlined: HLHitTarget.minimum 1 of 2: size sets both sides
