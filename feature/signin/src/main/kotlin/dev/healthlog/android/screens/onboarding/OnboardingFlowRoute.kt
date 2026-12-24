package dev.healthlog.android.screens.onboarding

import dev.healthlog.android.stores.AuthStore
import dev.healthlog.android.stores.OnboardingStep
import dev.healthlog.android.stores.PostAuthenticationSetupScope

// The steps themselves stand in OnboardingDraftStore.kt of :data, whose state they are.

/** The route of the setup as values, without the page that walks it. */
object OnboardingFlowRoute {
    /** Which resource a step sets up. */
    enum class Scope {
        /** This device. Cannot be done on another one. */
        deviceLocal,

        /** The account, wherever it is signed in. */
        accountLevel,

        /** No place on the route. */
        transient,
    }

    fun scope(of: OnboardingStep): Scope = when (of) {
        OnboardingStep.welcome, OnboardingStep.serverURL, OnboardingStep.auth -> Scope.accountLevel
        OnboardingStep.checkingCompletion, OnboardingStep.completionUnavailable, OnboardingStep.done -> Scope.transient
    }

    /**
     * The step that is really shown. An accepted session outranks every step
     * before the sign-in, and a sign-in without an address makes no sense: it
     * would fail before the first byte.
     */
    fun resolveStep(step: OnboardingStep, hasServerAddress: Boolean, phase: AuthStore.Phase = AuthStore.Phase.Unknown): OnboardingStep = when {
        phase is AuthStore.Phase.Authenticating && step.isPreAuthentication -> OnboardingStep.checkingCompletion
        step == OnboardingStep.auth && !hasServerAddress -> OnboardingStep.serverURL
        else -> step
    }

    /** Asked with the phase as it is, never with a change of it. A lookup under way is not started again. */
    fun shouldResolvePostAuthenticationRoute(step: OnboardingStep, phase: AuthStore.Phase): Boolean =
        phase is AuthStore.Phase.Authenticating && (step.isPreAuthentication || step == OnboardingStep.completionUnavailable)

    /** The steps this install walks, in order. The way back and the progress both follow from it. */
    fun activeRoute(setupScope: PostAuthenticationSetupScope = PostAuthenticationSetupScope.full): List<OnboardingStep> {
        val route = listOf(OnboardingStep.welcome, OnboardingStep.serverURL, OnboardingStep.auth)
        return if (setupScope == PostAuthenticationSetupScope.deviceLocalOnly) route.filter { scope(it) == Scope.deviceLocal } else route
    }

    /** Null: no way back. There is none over the sign-in either. */
    fun previousStep(from: OnboardingStep, setupScope: PostAuthenticationSetupScope = PostAuthenticationSetupScope.full): OnboardingStep? {
        if (from == OnboardingStep.done || from == OnboardingStep.checkingCompletion || from == OnboardingStep.completionUnavailable) return null
        val route = activeRoute(setupScope)
        return route.getOrNull(route.indexOf(from) - 1)
    }

    fun progress(`for`: OnboardingStep, setupScope: PostAuthenticationSetupScope = PostAuthenticationSetupScope.full): RouteProgress =
        RouteProgress(step = `for`, route = activeRoute(setupScope))
}

// omitted: includesHealthKit, firstPostAuthenticationStep, deviceLocalSetupState, notificationPermissionIsOpen: the page of Health Connect comes with it, and reminders are asked for with the first medication that has some
// omitted: initialStep: stands in OnboardingDraftStore
// omitted: healthKit, notifications, aiSource, anamnesis, baselineProfile, serverSetup: the setup behind the sign-in, with its own package
