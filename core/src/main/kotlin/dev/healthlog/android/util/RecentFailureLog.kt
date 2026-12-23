package dev.healthlog.android.util

import dev.healthlog.android.services.HTTPMethod
import java.time.Instant

/**
 * One failed request the server answered, as support needs it: the method, the
 * route with every id as `:id`, the status, the code and the request id. No
 * query, no body, no server name.
 */
data class RecentFailure(
    val at: Instant,
    val method: String,
    val route: String,
    val status: Int,
    val errorCode: String?,
    val requestId: String?,
    val kind: Kind,
) {
    enum class Kind(override val rawValue: String) : RawRepresentable {
        /** The server answered with a status other than 2xx. */
        status("status"),

        /** The server answered 2xx, but the body could not be read. */
        decoding("decoding"),
    }
}

/** The last few failures of this session, in memory only. Cleared on sign-out. */
class RecentFailureLog(capacity: Int = defaultCapacity, private val now: () -> Instant = { HLClock.now() }) {
    val capacity: Int = maxOf(1, capacity)

    /** Oldest first. */
    private val entries = ArrayDeque<RecentFailure>()

    fun record(failure: RecentFailure) = synchronized(entries) {
        entries.addLast(failure)
        while (entries.size > capacity) entries.removeAt(0)
    }

    /** Newest first. */
    fun snapshot(): List<RecentFailure> = synchronized(entries) { entries.toList().reversed() }

    fun clear() = synchronized(entries) { entries.clear() }

    /** What the server did not answer (offline, timeout, cancelled) has no id and is left out. */
    fun record(error: Throwable, method: HTTPMethod, path: String, response: HTTPURLResponse, body: ByteArray) {
        val kind = when (EndpointFailureDiagnostics.classify(error)) {
            EndpointFailureClass.status -> RecentFailure.Kind.status
            EndpointFailureClass.decoding -> RecentFailure.Kind.decoding
            else -> return
        }
        val isSuccessBody = response.statusCode in 200..299
        record(
            RecentFailure(
                at = now(),
                method = method.rawValue,
                route = EndpointRouteTemplate.template(path),
                status = response.statusCode,
                errorCode = if (isSuccessBody) null else ServerErrorID.fields(body).errorCode,
                requestId = ServerErrorID.extract(from = response, body = body),
                kind = kind,
            ),
        )
    }

    /**
     * The request id a banner shows for [error]: only for a 5xx or an
     * unreadable answer, and only while the failure is recent.
     */
    fun displayID(error: HLError): String? {
        val matches: (RecentFailure) -> Boolean = when {
            error is HLError.Server && error.status >= 500 -> { failure ->
                failure.kind == RecentFailure.Kind.status && failure.status == error.status
            }
            error is HLError.Decoding -> { failure -> failure.kind == RecentFailure.Kind.decoding }
            else -> return null
        }
        val newest = snapshot().firstOrNull(matches) ?: return null
        return if (newest.at >= now().addingTimeInterval(-displayWindow)) newest.requestId else null
    }

    companion object {
        /** The log of this process, which `APIClient` writes to. */
        val shared = RecentFailureLog()
        const val defaultCapacity = 5

        /** Seconds a banner may name an id. Better none than a stale one. */
        const val displayWindow = 15.0 * 60
    }
}

/** The plain lines about recent failures in a support report. */
object RecentFailureLines {
    fun lines(failures: List<RecentFailure>): List<String> =
        if (failures.isEmpty()) listOf("recent errors: none") else listOf("recent errors:") + failures.map { "  ${line(it)}" }

    /** `2026-10-16T09:12:03Z GET /api/medications/:id 500 internal_error id 3f9a2c1b-...` */
    fun line(failure: RecentFailure): String = listOfNotNull(
        iso8601(failure.at),
        failure.method,
        failure.route,
        if (failure.kind == RecentFailure.Kind.decoding) "${failure.status} unreadable" else "${failure.status}",
        failure.errorCode,
        failure.requestId?.let { "id $it" } ?: "no id",
    ).joinToString(" ")
}
