package dev.healthlog.android.screens.onboarding

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBars
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.testTag
import androidx.lifecycle.compose.LifecycleResumeEffect
import dev.healthlog.android.designsystem.Font
import dev.healthlog.android.designsystem.HLAccent
import dev.healthlog.android.designsystem.HLButton
import dev.healthlog.android.designsystem.HLColor
import dev.healthlog.android.designsystem.HLDateFormat
import dev.healthlog.android.designsystem.HLIconSize
import dev.healthlog.android.designsystem.HLRowIndicator
import dev.healthlog.android.designsystem.HLSpace
import dev.healthlog.android.designsystem.HLText
import dev.healthlog.android.designsystem.HlLogoutConfirmation
import dev.healthlog.android.designsystem.Image
import dev.healthlog.android.designsystem.LocalSafeAreaInsets
import dev.healthlog.android.designsystem.LogoutConfirmationState
import dev.healthlog.android.designsystem.ScrollView
import dev.healthlog.android.designsystem.Text
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.util.Task
import dev.healthlog.android.util.URL
import dev.healthlog.android.util.absoluteString
import dev.healthlog.android.util.appendingPathComponent
import java.time.Instant

/** Where a second factor is set up: on the server's own page. */
sealed interface MfaEnrollmentDestination {
    data class Web(val url: URL) : MfaEnrollmentDestination

    companion object {
        fun current(baseURL: URL): MfaEnrollmentDestination = Web(securitySettingsURL(baseURL))

        fun securitySettingsURL(baseURL: URL): URL = baseURL.appendingPathComponent("/settings/security")
    }
}

object MfaEnrollmentGateSheet {
    const val enrollButtonIdentifier = "mfaEnroll.enrollButton"
    const val signOutButtonIdentifier = "mfaEnroll.signOutButton"
    const val recheckButtonIdentifier = "mfaEnroll.recheckButton"
}

/**
 * Before the app while the server demands a second factor. Nobody is trapped:
 * signing out is always possible. Coming back from the browser looks once
 * whether the factor is there; then the app goes on without a new sign-in.
 */
@Composable
fun MfaEnrollmentGateSheet(
    destination: MfaEnrollmentDestination,
    requiredSince: Instant? = null,
    isRechecking: Boolean = false,
    recheckFoundNoFactor: Boolean = false,
    /** Gets true when the person asked for it. */
    onRecheck: (suspend (Boolean) -> Unit)? = null,
    onSignOut: suspend () -> Unit,
) {
    val logoutConfirmation = remember { LogoutConfirmationState() }
    // `scenePhase` back to active. The first resume is the page coming up.
    var wasPaused by remember { mutableStateOf(false) }
    LifecycleResumeEffect(onRecheck) {
        if (wasPaused && onRecheck != null) Task { onRecheck(false) }
        wasPaused = false
        onPauseOrDispose { wasPaused = true }
    }
    val insets = WindowInsets.systemBars.asPaddingValues()
    CompositionLocalProvider(LocalSafeAreaInsets provides PaddingValues(top = insets.calculateTopPadding(), bottom = insets.calculateBottomPadding())) {
        ScrollView(Modifier.background(HLColor.background)) {
            Column(Modifier.fillMaxWidth().padding(HLSpace.lg), Arrangement.spacedBy(HLSpace.lg)) {
                Column(verticalArrangement = Arrangement.spacedBy(HLSpace.sm)) {
                    Image("lock.shield.fill", font = Font.hlIcon(HLIconSize.display, Font.Weight.bold), foregroundStyle = HLAccent.userBrandTint)
                    Text(localizedString("mfaEnroll.title"), font = Font.hlTitle2, foregroundStyle = HLText.primary)
                }
                BodyCopy(requiredSince)
                Actions(destination, isRechecking, recheckFoundNoFactor, onRecheck, logoutConfirmation)
            }
        }
    }
    HlLogoutConfirmation(logoutConfirmation) { onSignOut() }
}

@Composable
private fun BodyCopy(requiredSince: Instant?) = Column(verticalArrangement = Arrangement.spacedBy(HLSpace.md)) {
    Text(localizedString("mfaEnroll.body"), font = Font.hlBody, foregroundStyle = HLText.secondary)
    if (requiredSince != null) {
        Text(localizedString("mfaEnroll.requiredSince %@", HLDateFormat.date(requiredSince, HLDateFormat.Style.long)), font = Font.hlBody, foregroundStyle = HLText.secondary)
    }
    // Whose rule it is. Without it the demand looks like a fault of the app.
    Text(localizedString("mfaEnroll.policyNote"), font = Font.hlCaption, foregroundStyle = HLText.tertiary)
}

@Composable
private fun Actions(
    destination: MfaEnrollmentDestination,
    isRechecking: Boolean,
    recheckFoundNoFactor: Boolean,
    onRecheck: (suspend (Boolean) -> Unit)?,
    logoutConfirmation: LogoutConfirmationState,
) = Column(verticalArrangement = Arrangement.spacedBy(HLSpace.sm)) {
    val openURL = LocalUriHandler.current
    HLButton(
        localizedString("mfaEnroll.enrollButton"), Modifier.testTag(MfaEnrollmentGateSheet.enrollButtonIdentifier), systemImage = HLRowIndicator.externalSymbol,
    ) {
        when (destination) {
            is MfaEnrollmentDestination.Web -> openURL.openUri(destination.url.absoluteString)
        }
    }
    Text(
        if (onRecheck == null) localizedString("mfaEnroll.web.returnHint") else localizedString("mfaEnroll.web.returnHint.recheck"),
        Modifier.fillMaxWidth(), Font.hlCaption, HLText.tertiary,
    )
    if (onRecheck != null) {
        HLButton(
            localizedString("mfaEnroll.recheckButton"), Modifier.testTag(MfaEnrollmentGateSheet.recheckButtonIdentifier),
            variant = HLButton.Variant.secondary, isLoading = isRechecking, enabled = !isRechecking,
        ) { Task { onRecheck(true) } }
        if (recheckFoundNoFactor && !isRechecking) {
            Text(localizedString("mfaEnroll.recheck.notYet"), Modifier.fillMaxWidth(), Font.hlCaption, HLText.secondary)
        }
    }
    HLButton(
        localizedString("mfaEnroll.signOutButton"), Modifier.testTag(MfaEnrollmentGateSheet.signOutButtonIdentifier), variant = HLButton.Variant.secondary,
        isLoading = logoutConfirmation.isSigningOut, enabled = !logoutConfirmation.isSigningOut, action = logoutConfirmation::request,
    )
    // After it nobody gets back in without a factor. The button says what it costs.
    Text(localizedString("mfaEnroll.signOutNote"), Modifier.fillMaxWidth(), Font.hlCaption, HLText.tertiary)
}
