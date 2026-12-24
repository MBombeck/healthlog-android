package dev.healthlog.android.screens.settings.sub

import dev.healthlog.android.models.AIAccountBlock
import dev.healthlog.android.models.AICapabilityKey
import dev.healthlog.android.models.AIUnavailableReason
import dev.healthlog.android.models.ReadingTimeZone
import dev.healthlog.android.services.ServerVersionInfo
import dev.healthlog.android.util.RecentFailure
import dev.healthlog.android.util.RecentFailureLines
import dev.healthlog.android.util.iso8601
import dev.healthlog.android.util.trimmingWhitespacesAndNewlines
import java.time.Instant

/**
 * What someone sends along with a question to the support: versions, settings
 * and the last errors. No name, no address, no value; every word is checked for
 * its form before it goes in.
 */
class SupportInfoReport(input: Input) {
    data class Input(
        val generatedAt: Instant,
        val marketingVersion: String?,
        val build: String?,
        val osVersion: String?,
        val deviceClass: String?,
        val appLanguage: String?,
        val server: ServerVersionInfo? = null,
        val lastKnownServerVersion: String? = null,
        val failures: List<RecentFailure> = emptyList(),
        val timeZone: String? = null,
        val modules: Map<String, Boolean>? = null,
        val ai: AIAccountBlock? = null,
    )

    val text: String = buildList {
        add("HealthLog support info")
        add("generated: ${iso8601(input.generatedAt)}")
        add("app: ${token(input.marketingVersion) ?: "unknown"} (${token(input.build) ?: "unknown"})")
        add("os: Android ${token(input.osVersion) ?: "unknown"}")
        add("device: ${token(input.deviceClass) ?: "unknown"}")
        add("language: ${token(input.appLanguage) ?: "unknown"}")
        add("server version: ${serverLine(input)}")
        addAll(accountLines(input))
        addAll(RecentFailureLines.lines(input.failures))
    }.joinToString("\n", postfix = "\n")

    companion object {
        private fun serverLine(input: Input): String {
            val version = token(input.server?.version)
            if (version != null) return token(input.server?.buildSha)?.let { "$version (build $it)" } ?: version
            return token(input.lastKnownServerVersion)?.let { "$it (last known, not reachable now)" } ?: "not reachable"
        }

        fun token(value: String?): String? = value?.trimmingWhitespacesAndNewlines()?.takeIf { it.length in 1..40 && isPlain(it, extra = ".-+_") }

        internal fun accountLines(input: Input): List<String> =
            listOf("time zone: ${zone(input.timeZone) ?: "unknown"}", modulesLine(input.modules)) + aiLines(input.ai)

        internal fun modulesLine(modules: Map<String, Boolean>?): String {
            if (modules == null) return "modules: not loaded"
            val on = modules.filterValues { it }.keys.mapNotNull(::code).sorted()
            return if (on.isEmpty()) "modules on: none" else "modules on: ${on.joinToString(", ")}"
        }

        internal fun aiLines(ai: AIAccountBlock?): List<String> {
            if (ai == null) return listOf("ai: not reported")
            return listOf("ai usage level: ${ai.usage?.level?.rawValue ?: "not reported"}") + AICapabilityKey.entries.map { key ->
                val state = ai.capabilities[key]
                val word = when {
                    state == null -> "not reported"
                    state.available -> "available"
                    else -> "unavailable (${state.reason?.takeIf { it != AIUnavailableReason.unknown }?.let { code(it.rawValue) } ?: "unknown"})"
                }
                "ai ${key.rawValue}: $word"
            }
        }

        internal fun zone(value: String?): String? = value?.takeIf { it.length in 1..64 && isPlain(it, extra = "/_+-") && ReadingTimeZone.zone(it) != null }

        internal fun code(value: String): String? = value.takeIf { it.length in 1..40 && isPlain(it, extra = "._-") }

        private fun isPlain(value: String, extra: String): Boolean = value.all { it in 'a'..'z' || it in 'A'..'Z' || it in '0'..'9' || it in extra }
    }
}

// inlined: lines: `text`
// omitted: appleHealth, appleHealthLoadFailed, appleHealthLines: the state of Health Connect, with the sync
