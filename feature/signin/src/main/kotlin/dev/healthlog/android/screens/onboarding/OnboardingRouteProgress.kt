package dev.healthlog.android.screens.onboarding

import dev.healthlog.android.stores.OnboardingStep
import dev.healthlog.android.util.localized

/** Where the person stands on the route that is really walked. A step that is not shown is not counted. */
class RouteProgress(step: OnboardingStep, route: List<OnboardingStep>) {
    /** From 1. */
    val position: Int = (anchor(step, route)?.let { route.indexOf(it) } ?: 0) + 1
    val total: Int = route.size
    val fraction: Double = if (total > 0) position.toDouble() / total else 0.0

    /** Read aloud: what the step is. */
    val label: String = label(step)

    /** Read aloud: where on the route it is. */
    val value: String = localized("onboarding.progress.position", position, total)

    private companion object {
        /** The lookup stands where the sign-in left the person, the end on the last step. */
        fun anchor(step: OnboardingStep, route: List<OnboardingStep>): OnboardingStep? = when (step) {
            OnboardingStep.checkingCompletion, OnboardingStep.completionUnavailable ->
                if (OnboardingStep.auth in route) OnboardingStep.auth else route.firstOrNull()
            OnboardingStep.done -> route.lastOrNull()
            else -> if (step in route) step else route.firstOrNull()
        }

        fun label(step: OnboardingStep): String = when (step) {
            OnboardingStep.welcome -> localized("onboarding.progress.welcome")
            OnboardingStep.serverURL -> localized("onboarding.progress.serverURL")
            OnboardingStep.auth -> localized("onboarding.progress.auth")
            OnboardingStep.checkingCompletion -> localized("onboarding.progress.checkingCompletion")
            OnboardingStep.completionUnavailable -> localized("onboarding.progress.completionUnavailable")
            OnboardingStep.healthKit -> localized("onboarding.progress.healthKit")
            OnboardingStep.notifications -> localized("onboarding.progress.notifications")
            OnboardingStep.aiSource -> localized("onboarding.progress.aiSource")
            OnboardingStep.anamnesis -> localized("onboarding.progress.anamnesis")
            OnboardingStep.baselineProfile -> localized("onboarding.progress.baselineProfile")
            OnboardingStep.serverSetup -> localized("setup.progress.label")
            OnboardingStep.done -> localized("Done")
        }
    }
}
