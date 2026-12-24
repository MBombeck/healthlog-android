package dev.healthlog.android.screens.onboarding

import dev.healthlog.android.stores.AuthStore
import dev.healthlog.android.stores.DeviceLocalSetupState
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
        OnboardingStep.healthKit, OnboardingStep.notifications -> Scope.deviceLocal
        OnboardingStep.welcome, OnboardingStep.serverURL, OnboardingStep.auth,
        OnboardingStep.aiSource, OnboardingStep.anamnesis, OnboardingStep.baselineProfile,
        -> Scope.accountLevel
        OnboardingStep.checkingCompletion, OnboardingStep.completionUnavailable, OnboardingStep.serverSetup, OnboardingStep.done -> Scope.transient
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

    /**
     * The steps this install walks, in order. The way back and the progress both
     * follow from it. A step that is not shown is not in it: somebody who comes
     * back on a new phone walks the two steps of the device and nothing else.
     */
    fun activeRoute(
        setupScope: PostAuthenticationSetupScope = PostAuthenticationSetupScope.full,
        includesHealthKit: Boolean = true,
    ): List<OnboardingStep> {
        val route = listOf(
            OnboardingStep.welcome, OnboardingStep.serverURL, OnboardingStep.auth, OnboardingStep.healthKit, OnboardingStep.notifications,
            OnboardingStep.aiSource, OnboardingStep.anamnesis, OnboardingStep.baselineProfile,
        ).filter { includesHealthKit || it != OnboardingStep.healthKit }
        return if (setupScope == PostAuthenticationSetupScope.deviceLocalOnly) route.filter { scope(it) == Scope.deviceLocal } else route
    }

    /** The first step behind the sign-in. */
    fun firstPostAuthenticationStep(includesHealthKit: Boolean): OnboardingStep =
        if (includesHealthKit) OnboardingStep.healthKit else OnboardingStep.notifications

    /** Null: no way back. There is none over the sign-in either. */
    fun previousStep(
        from: OnboardingStep,
        setupScope: PostAuthenticationSetupScope = PostAuthenticationSetupScope.full,
        includesHealthKit: Boolean = true,
    ): OnboardingStep? {
        // Without the page of Health Connect this one is the first behind the sign-in.
        if (!includesHealthKit && from == OnboardingStep.notifications) return null
        when (from) {
            OnboardingStep.done, OnboardingStep.checkingCompletion, OnboardingStep.completionUnavailable, OnboardingStep.healthKit -> return null
            else -> Unit
        }
        val route = activeRoute(setupScope, includesHealthKit)
        return route.getOrNull(route.indexOf(from) - 1)
    }

    fun progress(
        `for`: OnboardingStep,
        setupScope: PostAuthenticationSetupScope = PostAuthenticationSetupScope.full,
        includesHealthKit: Boolean = true,
    ): RouteProgress = RouteProgress(step = `for`, route = activeRoute(setupScope, includesHealthKit))

    /**
     * What this phone can say about its own setup. With Health Connect the note
     * that its page was answered, without it the question about notifications is
     * all the phone owes. What cannot be read is unknown, never work.
     */
    fun deviceLocalSetupState(includesHealthKit: Boolean, healthKitRequested: Boolean?, notificationPermissionOpen: Boolean?): DeviceLocalSetupState {
        val open = if (includesHealthKit) healthKitRequested?.not() else notificationPermissionOpen
        return when (open) {
            null -> DeviceLocalSetupState.unknown
            true -> DeviceLocalSetupState.outstanding
            false -> DeviceLocalSetupState.complete
        }
    }
}

// omitted: notificationPermissionIsOpen: OnboardingPermissions says it, only a page can ask the system
// omitted: initialStep: stands in OnboardingDraftStore
