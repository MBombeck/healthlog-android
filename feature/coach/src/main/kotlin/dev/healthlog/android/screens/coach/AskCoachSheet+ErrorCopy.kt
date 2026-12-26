package dev.healthlog.android.screens.coach

import dev.healthlog.android.models.AICapabilityKey
import dev.healthlog.android.models.AIRefusal
import dev.healthlog.android.models.AIUnavailableReason
import dev.healthlog.android.services.ai.CoachConversationStore
import dev.healthlog.android.services.ai.CoachServerError
import dev.healthlog.android.stores.AICapabilityGate
import dev.healthlog.android.util.HLError
import dev.healthlog.android.util.localized

/** What went wrong in a sentence that says what helps. */
internal fun AskCoachSheet.errorCopy(error: Exception, gate: AICapabilityGate): String = when (error) {
    is CoachServerError.Provider -> providerErrorCopy(error.code)
    is HLError -> hlErrorCopy(error, gate)
    else -> localized("Response failed. Please try again.")
}

internal fun AskCoachSheet.providerErrorCopy(code: String): String = when (code) {
    "coach.provider.none" -> localized("No AI provider is available. Set one up in Settings → Assistant.")
    "coach.provider.rate_limited" -> localized("The Coach is busy right now. Try again shortly.")
    "coach.budget.exceeded" -> localized("You've used today's AI budget. It resets tomorrow.")
    "coach.provider.credential_expired" -> localized("Your AI provider needs reconnecting. Check Settings → Assistant.")
    // The model thought and wrote nothing, also when it was asked again. Another one usually does.
    "coach.provider.reasoning_only" -> localized("coach.error.reasoningOnly")
    "coach.provider.timeout" -> localized("coach.error.providerTimeout")
    "coach.provider.unreachable" -> localized("coach.error.providerUnreachable")
    CoachConversationStore.messageTooLongCode -> localized("coach.error.messageTooLong %lld", CoachConversationStore.serverMessageLimit)
    CoachConversationStore.conversationGoneCode -> localized("coach.error.conversationGone")
    else -> localized("The Coach couldn't answer right now. Try again shortly.")
}

private fun AskCoachSheet.hlErrorCopy(error: HLError, gate: AICapabilityGate): String = when {
    error is HLError.AiUnavailable -> coachRefusalCopy(error.refusal)
    // The answer names a module, the capabilities the reason.
    error is HLError.ModuleDisabled -> coachRefusalCopy(AIRefusal.implied(by = gate.state(AICapabilityKey.coach), capability = AICapabilityKey.coach))
    error is HLError.RateLimited -> localized("The Coach is busy right now. Try again in a moment.")
    error == HLError.Offline || error is HLError.Network && error.underlying in unreachable -> localized("You're offline — the server Coach needs a connection.")
    error is HLError.Server && error.status == 403 && (error.code == null || error.code == AIRefusal.consentRequiredCode) ->
        localized("The Coach needs your consent to use external AI. Grant it in Settings → Assistant.")
    else -> localized("Response failed. Please try again.")
}

private val unreachable = setOf(HLError.Underlying.ConnectionLost, HLError.Underlying.DnsFailure, HLError.Underlying.Timeout)

/** One sentence for each reason there is no coach. */
fun AskCoachSheet.coachRefusalCopy(refusal: AIRefusal): String = when (refusal.impliedState.reason ?: AIUnavailableReason.unknown) {
    AIUnavailableReason.operatorDisabled -> localized("The Coach is turned off on your server.")
    AIUnavailableReason.notPermittedForRecord -> localized("The Coach isn't available for this person's data.")
    AIUnavailableReason.moduleDisabled -> localized("The Coach is off because a module it needs is turned off.")
    AIUnavailableReason.userDisabled -> localized("You've turned the Coach off. You can turn it back on in Settings.")
    AIUnavailableReason.noProvider -> localized("No AI provider is available. Set one up in Settings → Assistant.")
    AIUnavailableReason.consentRequired -> localized("The Coach needs your consent to use external AI. Grant it in Settings → Assistant.")
    AIUnavailableReason.usageLevel -> localized("ai.reason.usageLevel")
    AIUnavailableReason.checkFailed, AIUnavailableReason.unknown -> localized("The Coach isn't available right now. Try again later.")
}

/** A consent or a provider is missing. The sheet opens and offers that step. */
internal fun AskCoachSheet.waitsForSetup(gate: AICapabilityGate): Boolean {
    val state = gate.state(AICapabilityKey.coach)
    return !state.isAvailable && (state.reason == AIUnavailableReason.consentRequired || state.reason == AIUnavailableReason.noProvider)
}

/** Why there is no coach at all, or null when it may open. */
fun AskCoachSheet.coachEntryRefusal(gate: AICapabilityGate): AIRefusal? {
    val state = gate.state(AICapabilityKey.coach)
    if (state.isAvailable || waitsForSetup(gate)) return null
    return AIRefusal.implied(by = state, capability = AICapabilityKey.coach)
}

// inlined: serverErrorCopy: errorCopy
// omitted: byoErrorCopy: a key of one's own, see CoachConversationStore
// omitted: onDeviceGuardrail, foundationModelsUnavailable: no assistant answers on the phone itself
// omitted: t_the_coach_is_currently_unavailable_3aaf, coach_crisis_guardrail_body: what the model on the phone says when it is missing or refuses
