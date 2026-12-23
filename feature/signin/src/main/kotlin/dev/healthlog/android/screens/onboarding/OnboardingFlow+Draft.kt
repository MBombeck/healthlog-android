package dev.healthlog.android.screens.onboarding

import dev.healthlog.android.services.OidcStatus
import dev.healthlog.android.services.RegistrationStatus
import dev.healthlog.android.stores.OnboardingStep
import dev.healthlog.android.stores.PostAuthenticationSetupScope
import dev.healthlog.android.stores.WebLoginAvailability
import kotlinx.coroutines.Job

// The state of the flow lives in the draft of the container, so it outlives the page.

internal var OnboardingFlowModel.step: OnboardingStep
    get() = draft.step
    set(value) {
        draft.step = value
    }

internal var OnboardingFlowModel.hasStartedServerSetup: Boolean
    get() = draft.hasStartedServerSetup
    set(value) {
        draft.hasStartedServerSetup = value
    }

internal val OnboardingFlowModel.registrationEnabled: Boolean
    get() = draft.registrationEnabled

internal val OnboardingFlowModel.setupRequired: Boolean
    get() = draft.setupRequired

internal fun OnboardingFlowModel.applyRegistrationStatus(status: RegistrationStatus) {
    draft.registrationEnabled = status.registrationEnabled
    draft.setupRequired = status.setupRequired
}

internal var OnboardingFlowModel.oidcStatus: OidcStatus
    get() = draft.oidcStatus
    set(value) {
        draft.oidcStatus = value
    }

internal var OnboardingFlowModel.webLoginAvailability: WebLoginAvailability
    get() = draft.webLoginAvailability
    set(value) {
        draft.webLoginAvailability = value
    }

/** The lookup under way, kept so a sign-out can end it. */
internal var OnboardingFlowModel.routeResolution: Job?
    get() = draft.routeResolution
    set(value) {
        draft.routeResolution = value
    }

internal var OnboardingFlowModel.setupScope: PostAuthenticationSetupScope
    get() = draft.setupScope
    set(value) {
        draft.setupScope = value
    }

// omitted: inviteToken: no link can bring an invite into this app, see ServerAuthStep.kt
