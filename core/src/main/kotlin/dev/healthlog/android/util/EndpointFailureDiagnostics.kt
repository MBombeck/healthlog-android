package dev.healthlog.android.util

import dev.healthlog.android.models.APIRefusalDetail
import dev.healthlog.android.services.HLLog
import dev.healthlog.android.services.HTTPMethod
import java.util.UUID
import java.util.concurrent.CopyOnWriteArrayList
import kotlinx.coroutines.CancellationException

/** Turns a path into its route, so a log line names the endpoint and no data. */
object EndpointRouteTemplate {
    /** Query and fragment go: they can carry ids, dates and free text. */
    fun template(path: String): String {
        val base = path.takeWhile { it != '?' && it != '#' }
        if (base.isEmpty()) return "/"
        return base.split('/').joinToString("/") { if (isOpaqueIdentifier(it)) ":id" else it }
    }

    /** True when the segment looks like data of the caller and not like a part of a route. */
    internal fun isOpaqueIdentifier(segment: String): Boolean = when {
        segment.isEmpty() -> false
        '%' in segment -> true
        segment.all { it.isDigit() } -> true
        isCanonicalUUID(segment) -> true
        isPrefixedToken(segment) -> true
        segment.count { it.isDigit() } >= 8 -> true
        segment.length >= 24 -> true
        segment.any { it.isUpperCase() } && segment.any { it.isDigit() } -> true
        else -> false
    }

    private fun isCanonicalUUID(segment: String): Boolean = segment.length == 36 && tryOrNull { UUID.fromString(segment) } != null

    /** `hls_…`, `med_…`: a short prefix of letters, an underscore, then letters and digits. */
    private fun isPrefixedToken(segment: String): Boolean {
        val separator = segment.indexOf('_')
        if (separator < 0) return false
        val prefix = segment.substring(0, separator)
        val body = segment.substring(separator + 1)
        if (prefix.length !in 1..8 || !prefix.all { it.isLetter() }) return false
        return body.length >= 6 && body.all { it.isLetterOrDigit() }
    }
}

/** Coarse on purpose: slow, refused, nonsense or unreachable. */
enum class EndpointFailureClass(override val rawValue: String) : RawRepresentable {
    transport("transport"),
    timeout("timeout"),
    status("status"),
    decoding("decoding"),
    offline("offline"),
}

/**
 * A store effect whose session lease is missing or retired is right to do
 * nothing. It says so in the log, because an empty screen looks the same as one
 * that never loaded.
 */
object StoreEffectDiagnostics {
    enum class Store(override val rawValue: String) : RawRepresentable {
        dashboard("dashboard"),
        labs("labs"),
        medications("medications"),
        settings("settings"),
        measurements("measurements"),
        aiProvider("ai_provider"),
        charts("charts"),
        dailyBriefing("daily_briefing"),
        dashboardLayout("dashboard_layout"),
        healthScore("health_score"),
        insights("insights"),
        notifications("notifications"),
    }

    enum class Refusal(override val rawValue: String) : RawRepresentable {
        /** No lease: nobody admitted yet. The effect never started. */
        leaseUnavailable("lease_unavailable"),

        /** The lease was superseded in flight. The result belongs to an account that is no longer here. */
        leaseRetired("lease_retired"),

        /** The stream was cancelled before it answered. */
        loadInterrupted("load_interrupted"),

        /** The load ended in an error and published nothing. */
        loadFailed("load_failed"),
    }

    internal fun formatLine(store: Store, refusal: Refusal): String =
        "store-effect-refused store=${store.rawValue} reason=${refusal.rawValue}"

    private val observers = CopyOnWriteArrayList<Pair<UUID, (String) -> Unit>>()

    /** For tests. The line goes to the log either way. */
    fun addRefusalObserver(observer: (String) -> Unit): UUID = UUID.randomUUID().also { observers += it to observer }

    fun removeRefusalObserver(token: UUID) {
        observers.removeAll { it.first == token }
    }

    fun recordRefusal(refusal: Refusal, store: Store) {
        val line = formatLine(store, refusal)
        HLLog.api.debug(line)
        observers.forEach { it.second(line) }
    }
}

// omitted: sink, Sink: one global slot for tests; the observers above do the same without standing in each other's way
// omitted: formatForegroundPassLine, recordForegroundPass: the census of the foreground pass, which is not part of the proof

/** One line without personal data for each failed request. */
object EndpointFailureDiagnostics {
    /** Silent for a cancellation: that is intent, not an endpoint that misbehaved. */
    fun record(error: Throwable, method: HTTPMethod, path: String, elapsedMs: Long) {
        val failureClass = classify(error) ?: return
        HLLog.api.error(formatLine(method, path, status(error), failureClass, elapsedMs))
    }

    internal fun formatLine(method: HTTPMethod, path: String, status: Int, failureClass: EndpointFailureClass, elapsedMs: Long): String =
        "endpoint-failure method=${method.rawValue} route=${EndpointRouteTemplate.template(path)} status=$status " +
            "class=${failureClass.rawValue} elapsedMs=$elapsedMs"

    /** Null for what must not produce a line. */
    internal fun classify(error: Throwable): EndpointFailureClass? = when (error) {
        is CancellationException -> null
        is APIRefusalDetail -> EndpointFailureClass.status
        is HLError.Canceled -> null
        is HLError.Network -> if (error.underlying == HLError.Underlying.Timeout) EndpointFailureClass.timeout else EndpointFailureClass.transport
        is HLError.Offline -> EndpointFailureClass.offline
        is HLError.Decoding -> EndpointFailureClass.decoding
        // Everything the server answered with.
        is HLError.Server, is HLError.Unauthorized, is HLError.RateLimited, is HLError.AiUnavailable, is HLError.ModuleDisabled,
        is HLError.WriteConflictUnresolved, is HLError.RefusedWithReason, is HLError.IdempotencyReplayInFlight,
        is HLError.AccountDeletionPending, is HLError.MfaEnrollmentRequired,
        -> EndpointFailureClass.status
        // The client's own: no packet ever left.
        is HLError.NotPersisted, is HLError.ServerNotConfigured, is HLError.Unknown -> EndpointFailureClass.transport
        else -> EndpointFailureClass.transport
    }

    /** 0 means that no answer was seen. */
    internal fun status(error: Throwable): Int = when (error) {
        is APIRefusalDetail -> error.status
        is HLError.Server -> error.status
        is HLError.Unauthorized -> 401
        is HLError.RateLimited -> 429
        is HLError.AiUnavailable -> error.refusal.httpStatus
        is HLError.ModuleDisabled, is HLError.AccountDeletionPending, is HLError.MfaEnrollmentRequired -> 403
        is HLError.IdempotencyReplayInFlight -> 409
        else -> 0
    }
}
