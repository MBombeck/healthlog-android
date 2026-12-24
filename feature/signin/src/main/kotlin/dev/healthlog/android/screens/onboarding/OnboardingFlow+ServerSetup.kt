package dev.healthlog.android.screens.onboarding

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import dev.healthlog.android.models.SetupFeature
import dev.healthlog.android.models.SetupState
import dev.healthlog.android.stores.DeviceLocalSetupState
import dev.healthlog.android.stores.OnboardingStep
import dev.healthlog.android.stores.PostAuthenticationRoute
import dev.healthlog.android.stores.PostAuthenticationRouteInput
import dev.healthlog.android.stores.PostAuthenticationRouteResolver
import dev.healthlog.android.stores.SetupFlowModel
import dev.healthlog.android.stores.authenticatedRouteOwner
import dev.healthlog.android.util.tryOrNull

// A server from 1.50 on says where the setup stands, and the app goes on there.

/** What the account itself says about its setup. Null: nobody answered. */
internal fun accountSetupComplete(`for`: PostAuthenticationRoute): Boolean? = when (`for`) {
    PostAuthenticationRoute.authenticatedShell -> true
    PostAuthenticationRoute.setup -> false
    PostAuthenticationRoute.retryCompletionLookup -> null
}

/** What this sign-in heard from the server counts, else what the app remembers. */
internal fun setupKeyIsOpen(features: List<String>?, remembered: Boolean): Boolean = features?.let { SetupFeature.isOpen(it) } ?: remembered

/**
 * Reads where the setup stands and opens it there. False: the server does not
 * resolve it, or has nothing for this account, and the route from the account
 * goes on as before.
 */
internal suspend fun OnboardingFlowModel.enterServerSetupIfOwed(accountRoute: PostAuthenticationRoute, owner: PostAuthenticationRouteInput.Owner): Boolean {
    val transport = container.setupRepo
    val features = transport.serverFeatures()
    if (!setupKeyIsOpen(features = features, remembered = SetupFeature.isOpen(container.defaults))) return false
    val state = tryOrNull { transport.state() }
    if (authStore.authenticatedRouteOwner != owner) return true
    if (state == null) {
        // It resolves the setup and did not answer: asked again, never guessed.
        advance(to = OnboardingStep.completionUnavailable)
        return true
    }
    val owed = SetupFlowPlan.walksServerFlow(
        person = state.person, firstRunOwed = state.firstRunOwed, accountSetupComplete = accountSetupComplete(`for` = accountRoute),
    )
    if (!owed) {
        // No word from the server at all: the account decides.
        if (state.firstRunOwed != false && state.person.status != SetupState.FlowStatus.done) return false
        enter(PostAuthenticationRouteResolver.setupScope(accountSetupComplete = true, deviceLocalSetup = deviceLocalSetupState()))
        return true
    }
    val deviceLocal = deviceLocalSetupState()
    val model = SetupFlowModel(transport = transport, includesHealthKit = includesHealthKit)
    val hasScreen = model.begin(state = state, owesDeviceScreens = deviceLocal == DeviceLocalSetupState.outstanding)
    if (authStore.authenticatedRouteOwner != owner) return true
    if (!hasScreen) {
        // It stands on a page this version does not have. "Continue setting up" on the card leads on.
        enter(PostAuthenticationRouteResolver.setupScope(accountSetupComplete = true, deviceLocalSetup = deviceLocal))
        return true
    }
    draft.setupFlow = model
    advance(to = OnboardingStep.serverSetup)
    return true
}

/** The setup of the server, or the lookup again when the walk is gone. */
@Composable
internal fun OnboardingFlowModel.ServerSetupStep(permissions: OnboardingPermissions) {
    val model = draft.setupFlow
    if (model != null) {
        SetupFlowView(model, container, permissions, onFinished = this::finishOnboarding)
    } else {
        CompletionLookupStep()
        LaunchedEffect(Unit) { resolvePostAuthenticationRoute() }
    }
}
