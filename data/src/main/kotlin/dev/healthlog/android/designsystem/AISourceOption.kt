package dev.healthlog.android.designsystem

import dev.healthlog.android.services.AIMode
import dev.healthlog.android.util.localized

/** Whether a card of the choice between assistants can be chosen right now. */
sealed interface AISourceCardState {
    data object Available : AISourceCardState
    data class DisabledWithReason(val reason: String, val recovery: AISourceRecovery?) : AISourceCardState
}

/** The one way out of a card that cannot be chosen. */
enum class AISourceRecovery {
    openAssistantSettings,
    ;

    val actionTitle: String
        get() = localized("Set up a provider")
}

data class AISourceOption(val mode: AIMode, val state: AISourceCardState) {
    val id: String
        get() = mode.rawValue
    val isAvailable: Boolean
        get() = state == AISourceCardState.Available

    companion object
}

object AISourceOptions {
    /** No assistant first, because nothing leaves the phone with it. */
    fun offered(): List<AISourceOption> = listOf(AIMode.none, AIMode.online, AIMode.byoKey).map { AISourceOption(it, AISourceCardState.Available) }

    fun externalAICardState(hasServerProvider: Boolean): AISourceCardState = if (hasServerProvider) {
        AISourceCardState.Available
    } else {
        AISourceCardState.DisabledWithReason(
            localized("Requires a server AI provider. Set one up in Settings → Assistant."), recovery = AISourceRecovery.openAssistantSettings,
        )
    }
}

val AIMode.choiceSymbol: String
    get() = when (this) {
        AIMode.none, AIMode.onDevice -> "moon.zzz"
        AIMode.byoKey -> "key"
        AIMode.online -> "cloud"
    }

val AIMode.choiceTitle: String
    get() = when (this) {
        AIMode.none, AIMode.onDevice -> localized("No assistant")
        AIMode.byoKey -> localized("Own key")
        AIMode.online -> localized("External AI")
    }

val AIMode.choiceSubtitle: String
    get() = when (this) {
        AIMode.none, AIMode.onDevice -> localized("No AI surfaces. Your data stays as numbers and charts.")
        AIMode.byoKey -> localized("Use your own AI provider key. Requests go straight from this device to your provider.")
        AIMode.online -> localized("Richer findings and Coach from your server's AI provider. Needs a server connection.")
    }

// omitted: iphone.gen3, t_open_settings_3f94, t_on_device_e624, t_generated_privately_on_your_iphone_works_19c3, onDeviceAvailability, onDeviceCardState, openAppleIntelligenceSettings: no assistant answers on the phone itself, see OnDeviceHealthText
// omitted: coachChoice: the page of the coach asks for it and brings it along
