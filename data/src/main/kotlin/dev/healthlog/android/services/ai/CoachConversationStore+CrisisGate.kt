package dev.healthlog.android.services.ai

import dev.healthlog.android.services.HLLog

/** True when the turn ends here: the person hears of the numbers that help, and nothing is sent. */
internal fun CoachConversationStore.applyCrisisGate(to: String): Boolean {
    val match = CrisisGate.evaluate(to)
    if (match == null) {
        crisisNotice = null
        return false
    }
    HLLog.api.notice("Coach crisis gate fired (${match.kind.rawValue}, rule ${match.rule})")
    lastError = null
    crisisNotice = CrisisGateNotice.make(kind = match.kind)
    return true
}

// inlined: lastUserText: retryLastTurn
// omitted: isShowingGuardrailNotice, canOfferExternalArm, retryLastTurnExternally, isOnDeviceGuardrailBlock, isOnDeviceGuardrail: the way from the model on the phone to the server
