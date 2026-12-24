package dev.healthlog.android.models

import dev.healthlog.android.util.AppLanguage
import dev.healthlog.android.util.localized

/** The first sentence that is in the language of the app. A day whose every sentence is in another one gets a neutral one of the app. */
internal fun DailyDigest.lead(`for`: AppLanguage): String {
    val resolved = admittedResolvedLead
    if (resolved != null && reads(resolved.language ?: languageOf(source = resolved.source), `in` = `for`)) return resolved.text
    if (showsBriefingText && !briefingLead.isNullOrEmpty() && reads(languages?.briefing, `in` = `for`)) return briefingLead
    // An empty line stands only where the languages are unknown, as before.
    if (reads(languages?.response, `in` = `for`) && (line.isNotEmpty() || languages == null)) return line
    return ownLeadFallback
}

private val ownLeadFallback: String
    get() = localized("today.lead.ownFallback")

private fun DailyDigest.languageOf(source: String): String? = when (source) {
    "reaction" -> languages?.reaction
    "briefing" -> languages?.briefing
    else -> languages?.response
}

/** Only the language counts, not the region. A text that does not name its language passes. */
internal fun reads(language: String?, `in`: AppLanguage): Boolean {
    if (language.isNullOrEmpty()) return true
    return language.lowercase().split('-', '_').firstOrNull { it.isNotEmpty() }.orEmpty() == `in`.rawValue
}

internal fun DailyDigest.signalText(`for`: AppLanguage): String? {
    if (!showsBriefingText) return null
    if (deliversSignalLine) {
        val decided = signalLine?.takeIf { reads(it.language ?: languages?.briefing, `in` = `for`) } ?: return null
        return DailyDigest.joinSignal(headline = decided.headline, delta = decided.delta)
    }
    val signal = visibleTopSignal?.takeIf { it.headline.isNotEmpty() && reads(languages?.briefing, `in` = `for`) } ?: return null
    return DailyDigest.joinSignal(headline = signal.headline, delta = signal.delta)
}

// inlined: TextLanguages, response, briefing, reaction: inside DailyDigest, where the type belongs
