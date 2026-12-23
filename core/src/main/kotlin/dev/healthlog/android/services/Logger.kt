package dev.healthlog.android.services

/** Takes addresses, tokens and ids out of a line before it is written anywhere. */
object LogSanitizer {
    private val rules = listOf(
        Regex("[Bb]earer\\s+[A-Za-z0-9._\\-]+") to "[redacted-bearer]",
        Regex("(?i)(x-api-key|x-goog-api-key)\\s*:\\s*[^\\s,;]+") to "$1: [redacted-llm-key]",
        Regex("\\bsk-[A-Za-z0-9_-]{16,}") to "[redacted-llm-key]",
        Regex("(https?)://([^/\\s?#]+)(?:[/?#][^\\s]*)?") to "$1://$2",
        Regex("[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}", RegexOption.IGNORE_CASE) to "[redacted-email]",
        Regex("[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}") to "[redacted-uuid]",
        Regex("\\bhle_[A-Za-z0-9]+") to "[redacted-elevation]",
        Regex("\\b[a-z]{1,8}_[a-z][a-z0-9]{19,}\\b") to "[redacted-id]",
        Regex("(?:[A-Za-z0-9_-]{32,})") to "[redacted-token]",
    )

    fun redact(raw: String): String = rules.fold(raw) { line, (pattern, replacement) -> pattern.replace(line, replacement) }
}

object HLLog {
    const val subsystem = "HealthLog"

    val api = HLLogger("api")
    val auth = HLLogger("auth")
    val healthKit = HLLogger("healthkit")
    val storage = HLLogger("storage")
    val outbox = HLLogger("outbox")
    val cache = HLLogger("cache")
    val ui = HLLogger("ui")
    val security = HLLogger("security")
    val notifications = HLLogger("notifications")
    val watch = HLLogger("watch")

    /** Where lines go. The app sends them to `android.util.Log`; tests may collect them. */
    @Volatile
    var sink: (level: HLLogger.Level, category: String, line: String) -> Unit = { _, _, _ -> }
}

/**
 * One category. Every line passes [LogSanitizer].
 *
 * iOS marks single values private inside the string and the system hides them.
 * Android has no such thing: a value that is `.private` there does not go into
 * the message here at all.
 */
class HLLogger internal constructor(private val category: String) {
    enum class Level { debug, info, notice, warning, error, fault, critical }

    fun debug(message: String) = write(Level.debug, message)
    fun info(message: String) = write(Level.info, message)
    fun notice(message: String) = write(Level.notice, message)
    fun warning(message: String) = write(Level.warning, message)
    fun error(message: String) = write(Level.error, message)
    fun fault(message: String) = write(Level.fault, message)
    fun critical(message: String) = write(Level.critical, message)

    private fun write(level: Level, message: String) = HLLog.sink(level, category, LogSanitizer.redact(message))
}
