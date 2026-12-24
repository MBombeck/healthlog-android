package dev.healthlog.android.models

import dev.healthlog.android.util.RawRepresentable
import dev.healthlog.android.util.localized

/** The AI provider the account has on its server. From `Insight.swift`. */
enum class AIProvider(override val rawValue: String) : RawRepresentable {
    /** None. Never on the wire. */
    unconfigured("unconfigured"),
    anthropic("anthropic"),
    openai("openai"),
    local("local"),

    /** Any other service that speaks the same language. The server holds its address and key. */
    openaiCompatible("openaiCompatible"),
    ;

    val id: String
        get() = rawValue

    /** Null clears it on the server. */
    val wireValue: String?
        get() = when (this) {
            unconfigured -> null
            anthropic -> "ANTHROPIC"
            openai -> "OPENAI"
            local -> "LOCAL"
            openaiCompatible -> "OPENAI_COMPATIBLE"
        }

    val label: String
        get() = when (this) {
            unconfigured -> localized("Not configured")
            anthropic -> "Anthropic"
            openai -> "OpenAI"
            local -> localized("Local (Ollama / LM Studio)")
            openaiCompatible -> localized("insight.provider.openaiCompatible")
        }

    val subtitle: String
        get() = when (this) {
            unconfigured -> localized("No assistant provider is being used.")
            anthropic -> localized("API key from console.anthropic.com")
            openai -> localized("API key from platform.openai.com")
            local -> localized("Your own Ollama or LM Studio instance on the network.")
            openaiCompatible -> localized("An OpenAI-compatible endpoint configured on your server.")
        }

    val iconName: String
        get() = when (this) {
            unconfigured -> "questionmark.circle"
            anthropic -> "sparkles"
            openai -> "circle.hexagongrid.fill"
            local -> "server.rack"
            openaiCompatible -> "network"
        }

    val requiresKey: Boolean
        get() = this == anthropic || this == openai || this == local

    val supportsBaseUrl: Boolean
        get() = this == local

    val supportsModelOverride: Boolean
        get() = this == anthropic || this == openai || this == local

    companion object {
        /** Null for a provider this app does not know. */
        fun fromWire(raw: String?): AIProvider? = if (raw.isNullOrEmpty()) unconfigured else entries.firstOrNull { it.wireValue == raw }

        /** What a person can set up here. */
        val configurableCases: List<AIProvider>
            get() = listOf(anthropic, openai, local)
    }
}
