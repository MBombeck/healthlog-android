package dev.healthlog.android.screens.onboarding

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.autofill.ContentType
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.contentType
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import dev.healthlog.android.designsystem.Font
import dev.healthlog.android.designsystem.HLButton
import dev.healthlog.android.designsystem.HLCard
import dev.healthlog.android.designsystem.HLColor
import dev.healthlog.android.designsystem.HLLayout
import dev.healthlog.android.designsystem.HLLinkButton
import dev.healthlog.android.designsystem.HLRowTitle
import dev.healthlog.android.designsystem.HLSheetScaffold
import dev.healthlog.android.designsystem.HLSpace
import dev.healthlog.android.designsystem.HLText
import dev.healthlog.android.designsystem.HlFocusOnSettle
import dev.healthlog.android.designsystem.ScrollView
import dev.healthlog.android.designsystem.Text
import dev.healthlog.android.designsystem.TextField
import dev.healthlog.android.designsystem.Toggle
import dev.healthlog.android.designsystem.hlFieldPlate
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.services.MfaMethod
import dev.healthlog.android.stores.AuthStore
import dev.healthlog.android.util.Task
import dev.healthlog.android.util.trimmingWhitespacesAndNewlines

/** The `@State` of `MfaChallengeSheet`. */
internal class MfaChallengeSheetState(private val authStore: AuthStore) {
    var code by mutableStateOf("")
        private set
    var useRecovery by mutableStateOf(false)
        private set

    /** Off by default: a way around the second factor is only ever chosen. */
    var rememberDevice by mutableStateOf(false)

    /** Hidden with a recovery code: the server trusts no device for one. */
    val showRememberDevice: Boolean
        get() = !useRecovery

    /** Six digits for the app. A recovery code only has to be there. */
    val canSubmit: Boolean
        get() {
            val trimmed = code.trimmingWhitespacesAndNewlines()
            return if (useRecovery) trimmed.isNotEmpty() else trimmed.length == 6
        }

    /** Keeps digits only, and sends a full code at once. */
    fun type(text: String) {
        if (useRecovery) {
            code = text
            return
        }
        val digits = text.filter { it.isDigit() }.take(6)
        if (digits == code) return
        code = digits
        if (digits.length == 6 && !authStore.isWorking) Task { submit() }
    }

    fun toggleRecovery() {
        useRecovery = !useRecovery
        code = ""
    }

    suspend fun submit() {
        val trimmed = code.trimmingWhitespacesAndNewlines()
        if (trimmed.isEmpty()) return
        authStore.verifyMFA(if (useRecovery) MfaMethod.recovery else MfaMethod.totp, trimmed, rememberDevice = rememberDevice)
        // A wrong code leaves the field empty for the next one, which would otherwise not be sent on its own.
        if (authStore.mfaChallenge != null && authStore.lastError != null) code = ""
    }
}

/** The second factor after an accepted password. A wrong code keeps the sheet, an expired ticket ends it. */
@Composable
fun MfaChallengeSheet(challenge: AuthStore.MfaChallenge, authStore: AuthStore) {
    val state = remember { MfaChallengeSheetState(authStore) }
    val codeFocused = remember { FocusRequester() }
    HLSheetScaffold(localizedString("onboarding.mfa.navTitle")) {
        ScrollView {
            Column(Modifier.fillMaxWidth().padding(top = HLSpace.md), Arrangement.spacedBy(HLSpace.lg)) {
                state.header()
                HLCard(modifier = Modifier.padding(horizontal = HLSpace.lg)) { state.codeField(codeFocused) }
                if (state.showRememberDevice) state.rememberDeviceToggle()
                if (challenge.offersRecovery) state.recoveryToggle()
                authStore.lastError?.let { err ->
                    Text(err.signInFacingDescription, Modifier.padding(horizontal = HLSpace.xl).testTag("mfa.error"), Font.hlSubhead, HLColor.statusBad)
                }
                HLButton(
                    localizedString("onboarding.mfa.verify"),
                    // The edges of the card, not a margin of its own.
                    Modifier.padding(horizontal = HLLayout.pageMargin).testTag("mfa.verifyCTA"),
                    size = HLButton.Size.large, isLoading = authStore.isWorking, enabled = state.canSubmit && !authStore.isWorking,
                ) { Task { state.submit() } }
                Spacer(Modifier.height(HLSpace.xxl))
            }
        }
    }
    HlFocusOnSettle(codeFocused)
}

@Composable
private fun MfaChallengeSheetState.header() = Column(
    Modifier.fillMaxWidth().padding(horizontal = HLSpace.xl),
    Arrangement.spacedBy(HLSpace.sm),
) {
    Text(localizedString("onboarding.mfa.title"), font = Font.hlTitle2, foregroundStyle = HLText.primary)
    Text(
        if (useRecovery) localizedString("onboarding.mfa.recovery.subtitle") else localizedString("onboarding.mfa.subtitle"),
        font = Font.hlBody, foregroundStyle = HLText.secondary,
    )
}

@Composable
private fun MfaChallengeSheetState.codeField(codeFocused: FocusRequester) = Column(verticalArrangement = Arrangement.spacedBy(HLSpace.xs)) {
    val label = if (useRecovery) localizedString("onboarding.mfa.field.recovery") else localizedString("onboarding.mfa.field.code")
    Text(label, font = Font.hlCaption, foregroundStyle = HLText.secondary)
    TextField(
        "", code, { type(it) },
        Modifier.hlFieldPlate().focusRequester(codeFocused).testTag("mfa.codeField").semantics {
            contentDescription = label
            contentType = ContentType.SmsOtpCode
        },
        Font.hlTitle3.monospacedDigit(), HLText.primary,
        keyboardOptions = if (useRecovery) {
            KeyboardOptions(capitalization = KeyboardCapitalization.Characters, autoCorrectEnabled = false)
        } else {
            KeyboardOptions(keyboardType = KeyboardType.Number)
        },
    )
}

/** Says how long the device is trusted. It is a way around the second factor. */
@Composable
private fun MfaChallengeSheetState.rememberDeviceToggle() =
    Toggle(rememberDevice, { rememberDevice = it }, Modifier.padding(horizontal = HLSpace.xl).testTag("mfa.rememberDeviceToggle")) {
        Column(verticalArrangement = Arrangement.spacedBy(HLSpace.xxs)) {
            HLRowTitle(localizedString("onboarding.mfa.rememberDevice"))
            Text(localizedString("onboarding.mfa.rememberDevice.caption"), font = Font.hlCaption, foregroundStyle = HLText.secondary)
        }
    }

@Composable
private fun MfaChallengeSheetState.recoveryToggle() = HLLinkButton(
    if (useRecovery) localizedString("onboarding.mfa.useAuthenticator") else localizedString("onboarding.mfa.useRecovery"),
    Modifier.padding(horizontal = HLSpace.xl).testTag("mfa.recoveryToggle"),
    alignment = HLLinkButton.Alignment.leading,
    action = this::toggleRecovery,
)

// omitted: passkeySupportedForHost, showWebAuthn, webAuthnButton: security keys are used in the browser, where the server's own page asks for them
// omitted: HLLayout.pageMargin 1 of 2: around the button of the security key
// inlined: HLSpace.md 1 of 2, HLRadius.sm 0 of 1: hlFieldPlate
