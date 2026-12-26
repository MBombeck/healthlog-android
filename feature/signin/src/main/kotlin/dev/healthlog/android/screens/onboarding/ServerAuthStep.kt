package dev.healthlog.android.screens.onboarding

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntSize
import dev.healthlog.android.designsystem.Font
import dev.healthlog.android.designsystem.HLBadge
import dev.healthlog.android.designsystem.HLButton
import dev.healthlog.android.designsystem.HLCard
import dev.healthlog.android.designsystem.HLColor
import dev.healthlog.android.designsystem.HLLayout
import dev.healthlog.android.designsystem.HLLinkButton
import dev.healthlog.android.designsystem.HLOnboardingPage
import dev.healthlog.android.designsystem.HLOnboardingTitle
import dev.healthlog.android.designsystem.HLRowIndicator
import dev.healthlog.android.designsystem.HLSheet
import dev.healthlog.android.designsystem.HLSheetScaffold
import dev.healthlog.android.designsystem.HLSpace
import dev.healthlog.android.designsystem.HLText
import dev.healthlog.android.designsystem.HLTextField
import dev.healthlog.android.designsystem.HLTextLink
import dev.healthlog.android.designsystem.HlFocusOnSettle
import dev.healthlog.android.designsystem.Image
import dev.healthlog.android.designsystem.LocalDismiss
import dev.healthlog.android.designsystem.OnChange
import dev.healthlog.android.designsystem.ScrollView
import dev.healthlog.android.designsystem.Sheet
import dev.healthlog.android.designsystem.Text
import dev.healthlog.android.designsystem.hlAnimation
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.designsystem.swiftUISpring
import dev.healthlog.android.services.ConfiguredServerSnapshot
import dev.healthlog.android.services.KeychainStoring
import dev.healthlog.android.services.OidcStatus
import dev.healthlog.android.stores.AuthStore
import dev.healthlog.android.stores.WebLoginAvailability
import dev.healthlog.android.stores.loginWithWebLogin
import dev.healthlog.android.util.HLError
import dev.healthlog.android.util.Task
import dev.healthlog.android.util.URL
import dev.healthlog.android.util.absoluteString
import dev.healthlog.android.util.localized
import dev.healthlog.android.util.trimmingWhitespacesAndNewlines
import kotlinx.coroutines.delay

object ServerAuthStep {
    /** Whether this server sends the sign-in to the browser. */
    fun prefersWebHandoff(keychain: KeychainStoring?): Boolean =
        keychain != null && ConfiguredServerSnapshot.resolve(keychain).prefersWebHandoff

    /** The policy of the person's own server. None while there is no server. */
    fun privacyPolicyURL(keychain: KeychainStoring?): URL? = ConfiguredServerSnapshot.resolve(keychain).privacyPolicyURL

    /** With the challenge still there the person closed the sheet, and the old error goes too. One the store ended keeps its message. */
    fun mfaSheetClosed(authStore: AuthStore) = if (authStore.mfaChallenge != null) authStore.cancelMFA() else authStore.dismissMfaChallenge()
}

/** The `@State` of `ServerAuthStep`. */
private class ServerAuthStepState {
    var email by mutableStateOf("")
    var password by mutableStateOf("")
    var emailSectionLatched by mutableStateOf(false)

    /** The form was asked for, and gets the keyboard once it stands. */
    var pendingEmailFocus by mutableStateOf(false)
    val emailField = FocusRequester()
    val passwordField = FocusRequester()
    var hasFocus by mutableStateOf(false)

    fun revealEmailSection(isShowing: Boolean) {
        val carriesFocus = AuthStepFormVisibility.revealCarriesFocus(wasShowing = isShowing)
        emailSectionLatched = true
        if (carriesFocus) pendingEmailFocus = true
    }
}

/**
 * The ways into the account that this server really opens: its own page in the
 * browser, the password, the identity provider, a new account. And the way back
 * to the address, always.
 */
@Composable
fun ServerAuthStep(
    authStore: AuthStore,
    server: ConfiguredServerSnapshot,
    registrationEnabled: Boolean,
    prefilledInviteToken: String? = null,
    setupRequired: Boolean = false,
    oidcStatus: OidcStatus = OidcStatus.unknown,
    webLoginAvailability: WebLoginAvailability = WebLoginAvailability.probing,
    onChangeServer: (() -> Unit)? = null,
) {
    val state = remember { ServerAuthStepState() }
    var showRegistration by rememberSaveable { mutableStateOf(false) }
    val visibility = AuthStepFormVisibility(
        prefersWebHandoff = server.prefersWebHandoff,
        availability = webLoginAvailability,
        latched = state.emailSectionLatched || authStore.passwordFallbackRevealed,
        // The app has no passkeys of its own, the browser has.
        passkeySupported = false,
    )
    // The refusal goes with the first change of a field.
    OnChange(state.email) { _, _ -> authStore.clearErrorOnEdit() }
    OnChange(state.password) { _, _ -> authStore.clearErrorOnEdit() }

    // Who comes with an invite wants a new account. A server that only knows its identity provider takes no form.
    var offeredRegistration by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        if (prefilledInviteToken != null && !offeredRegistration && !oidcStatus.hidesPasswordAffordances) showRegistration = true
        offeredRegistration = true
    }

    HLOnboardingPage {
        Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(HLSpace.lg), Alignment.CenterHorizontally) {
            Column(Modifier.fillMaxWidth().padding(start = HLSpace.xl, top = HLSpace.xxl, end = HLSpace.xl), Arrangement.spacedBy(HLSpace.sm)) {
                HLOnboardingTitle(localizedString("Sign in"))
                Text(localizedString("Sign in to your HealthLog account."), font = Font.hlBody, foregroundStyle = HLText.secondary)
            }
            if (prefilledInviteToken != null) InviteBanner()
            if (visibility.showsWebHandoffCTA) {
                WebHandoffSection(authStore, oidcStatus, onFallback = { state.revealEmailSection(isShowing = visibility.showsEmailSection) })
            }
            if (oidcStatus.hidesPasswordAffordances) {
                // Why the usual ways are missing.
                Text(
                    localizedString("onboarding.sso.onlyNote"), Modifier.fillMaxWidth().padding(horizontal = HLSpace.xl).testTag("onboarding.sso.onlyNote"),
                    Font.hlSubhead, HLText.secondary,
                )
            }
            val spring = swiftUISpring<Float>(response = 0.3, dampingFraction = 0.85, visibilityThreshold = 0.005f)
            val sizeSpring = swiftUISpring<IntSize>(response = 0.3, dampingFraction = 0.85)
            AnimatedVisibility(
                visible = !oidcStatus.hidesPasswordAffordances && visibility.showsEmailSection,
                enter = fadeIn(hlAnimation(spring)) + expandVertically(hlAnimation(sizeSpring), Alignment.Top),
                exit = fadeOut(hlAnimation(spring)) + shrinkVertically(hlAnimation(sizeSpring), Alignment.Top),
            ) {
                LaunchedEffect(Unit) { if (visibility.mayLatchOnAppear) state.emailSectionLatched = true }
                state.EmailSection(authStore)
            }
            authStore.lastError?.let { SignInError(it, server) }
            Column(
                Modifier.padding(start = HLSpace.xl, end = HLSpace.xl, bottom = HLSpace.xxxl),
                Arrangement.spacedBy(HLSpace.sm),
                Alignment.CenterHorizontally,
            ) {
                if (oidcStatus.enabled) {
                    // The label comes from the server and is shown as it is.
                    HLButton(
                        oidcStatus.buttonLabel ?: localizedString("onboarding.sso.title"), Modifier.testTag("onboarding.ssoCTA"),
                        systemImage = "person.badge.key.fill", variant = HLButton.Variant.secondary,
                    ) { Task { authStore.loginWithSSO() } }
                }
                if (registrationEnabled && !oidcStatus.hidesPasswordAffordances) {
                    HLButton(
                        localizedString("onboarding.auth.createAccount"), Modifier.testTag("onboarding.registerCTA"),
                        systemImage = "person.crop.circle.badge.plus", variant = HLButton.Variant.secondary,
                    ) { showRegistration = true }
                }
                if (onChangeServer != null) {
                    HLTextLink(
                        localizedString("onboarding.auth.changeServer"), Modifier.padding(top = HLSpace.xs).testTag("onboarding.changeServerCTA"),
                        Font.hlCaption, action = onChangeServer,
                    )
                }
                server.privacyPolicyURL?.let {
                    HLTextLink(
                        localizedString("onboarding.privacy.link"), it.absoluteString, Modifier.padding(top = HLSpace.sm).testTag("onboarding.privacyLink"),
                        Font.hlCaption,
                    )
                }
            }
        }
    }
    Sheet(showRegistration, onDismiss = { showRegistration = false }) { RegistrationSheet(authStore, prefilledInviteToken, setupRequired) }
    Sheet(authStore.mfaChallenge, onDismiss = { ServerAuthStep.mfaSheetClosed(authStore) }) { MfaChallengeSheet(it, authStore) }
}

/** That an invite came with the address. The invite itself is a secret and never shown. */
@Composable
private fun InviteBanner() = HLCard(modifier = Modifier.padding(horizontal = HLSpace.xl).testTag("onboarding.inviteBanner").semantics(mergeDescendants = true) {}) {
    Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(HLSpace.sm), Alignment.CenterVertically) {
        Image("envelope.badge.person.crop.fill", font = Font.hlHeadline, foregroundStyle = HLText.primary)
        Column(Modifier.weight(1f), Arrangement.spacedBy(HLSpace.xxs)) {
            Text(localizedString("onboarding.invite.banner.title"), font = Font.hlHeadline, foregroundStyle = HLText.primary)
            Text(localizedString("onboarding.invite.banner.subtitle"), font = Font.hlCaption, foregroundStyle = HLText.secondary)
        }
    }
}

@Composable
private fun WebHandoffSection(authStore: AuthStore, oidcStatus: OidcStatus, onFallback: () -> Unit) = Column(
    Modifier.padding(horizontal = HLSpace.xl),
    Arrangement.spacedBy(HLSpace.xs),
    Alignment.CenterHorizontally,
) {
    HLButton(
        localizedString("onboarding.webLogin.cta"), Modifier.testTag("onboarding.webLoginCTA"), systemImage = HLRowIndicator.externalSymbol,
        size = HLButton.Size.large, isLoading = authStore.isWorking,
    ) { Task { authStore.loginWithWebLogin() } }
    Text(
        localizedString("onboarding.webLogin.hint"), Modifier.padding(top = HLSpace.xxs), Font.hlCaption, HLText.secondary,
        multilineTextAlignment = TextAlign.Center,
    )
    // A server that takes no password must not offer one.
    if (!oidcStatus.hidesPasswordAffordances) {
        HLLinkButton(
            localizedString("onboarding.webLogin.fallbackPassword"), Modifier.padding(top = HLSpace.xs).testTag("onboarding.webLoginFallback"), action = onFallback,
        )
    }
}

@Composable
private fun SignInError(err: HLError, server: ConfiguredServerSnapshot) {
    Text(err.signInFacingDescription, Modifier.padding(horizontal = HLSpace.xl).testTag("onboarding.auth.errorBanner"), Font.hlSubhead, HLColor.statusBad)
    // The one refusal the person can settle at once, in the browser on the own server.
    val baseURL = server.baseURL
    if (err == HLError.MfaEnrollmentRequired && baseURL != null) {
        val openURL = LocalUriHandler.current
        HLButton(
            localizedString("mfaEnroll.enrollButton"), Modifier.padding(horizontal = HLSpace.xl).testTag("onboarding.auth.mfaEnrollButton"),
            systemImage = HLRowIndicator.externalSymbol, variant = HLButton.Variant.secondary,
        ) { openURL.openUri(MfaEnrollmentDestination.securitySettingsURL(baseURL).absoluteString) }
    }
}

@Composable
private fun ServerAuthStepState.EmailSection(authStore: AuthStore) {
    val signInAnchor = remember { BringIntoViewRequester() }
    val login: () -> Unit = { Task { authStore.login(email = email, password = password) } }
    // The keyboard must not hide the button: whoever is in a field sees it above the keys.
    LaunchedEffect(hasFocus) {
        if (!hasFocus) return@LaunchedEffect
        delay(keyboardRises)
        signInAnchor.bringIntoView()
    }
    LaunchedEffect(pendingEmailFocus) {
        if (!pendingEmailFocus) return@LaunchedEffect
        delay(HLSheet.focusDelay)
        emailField.requestFocus()
        pendingEmailFocus = false
    }
    Column(Modifier.padding(horizontal = HLSpace.xl), Arrangement.spacedBy(HLSpace.sm)) {
        HLCard {
            Column(Modifier.onFocusChanged { hasFocus = it.hasFocus }, Arrangement.spacedBy(HLSpace.md)) {
                HLTextField(
                    localizedString("onboarding.auth.field.email"), email, { email = it }, HLTextField.Kind.email, Modifier.focusRequester(emailField),
                    ImeAction.Next, KeyboardActions(onNext = { passwordField.requestFocus() }),
                )
                HLTextField(
                    localizedString("onboarding.auth.field.password"), password, { password = it }, HLTextField.Kind.password,
                    Modifier.focusRequester(passwordField), ImeAction.Go, KeyboardActions(onGo = { login() }),
                )
            }
        }
        HLButton(
            localizedString("Sign in"), Modifier.bringIntoViewRequester(signInAnchor).testTag("onboarding.passwordLoginCTA"),
            size = HLButton.Size.large, isLoading = authStore.isWorking, action = login,
        )
    }
}

/** Milliseconds until the keyboard stands and the view has its new height. */
private const val keyboardRises = 300L

// inlined: inviteBanner: InviteBanner
// omitted: passkeyPrimaryCTA, passkeySupportedForHost: passkeys are used in the browser, on the server's own page
// inlined: showsWebHandoff, formVisibility, scrollContent, mfaSheetBinding, login: parts of the composables above
// omitted: onboarding_passkey_divideror, size 1: the line between the passkey and the password, with the passkey
// inlined: webHandoffSection, emailSection, privacyLink: parts of the composables above
// omitted: signInAnchor: `BringIntoViewRequester` in EmailSection

/** The `@State` of `RegistrationSheet`. */
private class RegistrationSheetState {
    var email by mutableStateOf("")
    var username by mutableStateOf("")
    var password by mutableStateOf("")
    var setupToken by mutableStateOf("")
    var localError: String? by mutableStateOf(null)

    suspend fun register(authStore: AuthStore, inviteToken: String?, setupRequired: Boolean, dismiss: () -> Unit) {
        localError = null
        val issue = RegistrationFormRules.firstIssue(email, username, password, setupRequired, setupToken)
        if (issue != null) {
            localError = RegistrationFormRules.message(issue)
            return
        }
        val token = setupToken.trimmingWhitespacesAndNewlines()
        authStore.register(
            email = email,
            username = RegistrationFormRules.normalizedUsername(username),
            password = password,
            inviteToken = inviteToken,
            setupToken = if (setupRequired && token.isNotEmpty()) token else null,
        )
        when (authStore.phase) {
            is AuthStore.Phase.Authenticating, is AuthStore.Phase.Authenticated -> dismiss()
            is AuthStore.Phase.Unknown, is AuthStore.Phase.Unauthenticated ->
                if (RegistrationFormRules.isSetupRequiredRefusal(authStore.lastError)) {
                    localError = RegistrationFormRules.message(RegistrationFormRules.Issue.setupToken)
                } else if (inviteToken != null && authStore.lastError?.isInvalidInviteError == true) {
                    localError = localized("onboarding.registration.invite.invalid")
                }
        }
    }
}

/** A new account on the chosen server. The form checks first what the server would refuse. */
@Composable
private fun RegistrationSheet(authStore: AuthStore, prefilledInviteToken: String?, setupRequired: Boolean) {
    val state = remember { RegistrationSheetState() }
    val dismiss = LocalDismiss.current
    val focused = remember { FocusRequester() }
    HLSheetScaffold(localizedString("onboarding.registration.navTitle")) {
        ScrollView {
            Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(HLSpace.lg)) {
                Text(
                    localizedString("Create your HealthLog account on the selected server. You can then sign in with passkey, email, or both."),
                    Modifier.padding(start = HLSpace.xl, top = HLSpace.md, end = HLSpace.xl), Font.hlBody, HLText.secondary,
                )
                if (prefilledInviteToken != null) {
                    HLBadge(
                        localizedString("onboarding.registration.invite.applied"), Modifier.padding(horizontal = HLSpace.xl).testTag("onboarding.inviteAppliedChip"),
                        icon = "checkmark.seal.fill", tone = HLBadge.Tone.success,
                    )
                }
                HLCard(modifier = Modifier.padding(horizontal = HLSpace.lg)) {
                    Column(verticalArrangement = Arrangement.spacedBy(HLSpace.md)) {
                        HLTextField(
                            localizedString("onboarding.auth.field.email"), state.email, { state.email = it }, HLTextField.Kind.email,
                            Modifier.focusRequester(focused),
                        )
                        HLTextField(
                            localizedString("onboarding.auth.field.username"), state.username, { state.username = it }, HLTextField.Kind.plain,
                        )
                        HLTextField(
                            localizedString("onboarding.auth.field.passwordMinCount %lld", RegistrationFormRules.passwordMinLength),
                            state.password, { state.password = it }, HLTextField.Kind.newPassword,
                        )
                        if (setupRequired) RegistrationSetupTokenField(state.setupToken) { state.setupToken = it }
                    }
                }
                (state.localError ?: authStore.lastError?.signInFacingDescription)?.let {
                    Text(it, Modifier.padding(horizontal = HLSpace.xl), Font.hlSubhead, HLColor.statusBad)
                }
                HLButton(
                    localizedString("onboarding.registration.submit"),
                    // The edges of the card, not a margin of its own.
                    Modifier.padding(horizontal = HLLayout.pageMargin).testTag("onboarding.registrationSubmit"),
                    size = HLButton.Size.large, isLoading = authStore.isWorking,
                ) { Task { state.register(authStore, prefilledInviteToken, setupRequired, dismiss) } }
                Spacer(Modifier.height(HLSpace.xxl))
            }
        }
    }
    HlFocusOnSettle(focused)
}

/** Catches an address that is none, before the server has to. The server stays the judge. */
object RegistrationEmailValidator {
    private val pattern = Regex("^[A-Z0-9._%+-]+@[A-Z0-9.-]+\\.[A-Z]{2,}$", RegexOption.IGNORE_CASE)

    fun isValid(email: String): Boolean = pattern.matches(email.trimmingWhitespacesAndNewlines())
}

// omitted: HLSpace.xl 12 of 13, font hlCaption 4 of 5, font hlSubhead 3 of 4: the passkey
// inlined: inviteAppliedChip: in the sheet
// inlined: HLSpace.sm 5 of 6: the column around the form and its button is one
