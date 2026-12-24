package dev.healthlog.android.services.ai

import dev.healthlog.android.util.RawRepresentable

/** A provider the phone speaks to itself, with a key of the person's own. */
enum class BYOProviderID(override val rawValue: String) : RawRepresentable {
    openAI("openai"),
    anthropic("anthropic"),
    gemini("gemini"),

    /** Any other service that speaks the same language. */
    openAICompatible("openaiCompatible"),
    ;

    val id: String
        get() = rawValue

    val displayName: String
        get() = when (this) {
            openAI -> "OpenAI"
            anthropic -> "Anthropic"
            gemini -> "Google Gemini"
            openAICompatible -> "OpenAI-compatible"
        }

    /** While nobody names another. */
    val defaultModel: String
        get() = when (this) {
            openAI -> "gpt-4o-mini"
            anthropic -> "claude-3-5-haiku-latest"
            gemini -> "gemini-1.5-flash"
            openAICompatible -> "gpt-4o-mini"
        }

    val requiresBaseURL: Boolean
        get() = this == openAICompatible
}
