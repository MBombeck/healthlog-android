package dev.healthlog.android.screens.insights.sub

import dev.healthlog.android.models.AICapabilityState
import dev.healthlog.android.models.AIConsentStatus
import dev.healthlog.android.models.AIProvider
import dev.healthlog.android.models.AIProviderState
import dev.healthlog.android.models.AIStandingConsent
import dev.healthlog.android.models.AIUnavailableReason
import dev.healthlog.android.services.AIMode

/** Whether the overview offers the way back to a coach that only waits for a consent. */
object InsightsCoachReengage {
    /**
     * With a verdict of the server on the consent that verdict is the only
     * signal. A server without one is asked for the capability, and an older
     * one still leaves it to what this phone knows: a provider is there and
     * nobody agreed to it yet.
     */
    fun isCoachReengageAvailable(
        consent: AIStandingConsent? = null,
        provider: AIProviderState? = null,
        aiMode: AIMode,
        /** Null on a server that reports no capabilities. */
        coachCapability: AICapabilityState? = null,
        resolvedProvider: AIProvider,
        hasConsentForProvider: Boolean,
        isServerManagedAvailable: Boolean = false,
        hasServerManagedConsent: Boolean = false,
        isAIExplicitlyUnavailable: Boolean = false,
    ): Boolean {
        consentRequestWanted(consent, provider)?.let { return it }
        return when {
            aiMode != AIMode.none -> false
            coachCapability != null -> coachCapability.reason == AIUnavailableReason.consentRequired
            isAIExplicitlyUnavailable -> false
            isServerManagedAvailable -> !hasServerManagedConsent
            else -> resolvedProvider != AIProvider.unconfigured && !hasConsentForProvider
        }
    }

    /** The rule of the server: ask when a consent is needed and this person may set AI up for the record. Null without a verdict. */
    fun consentRequestWanted(consent: AIStandingConsent?, provider: AIProviderState?): Boolean? {
        val verdict = consent?.verdict ?: return null
        return verdict == AIConsentStatus.needed && provider?.canConfigure == true
    }
}
