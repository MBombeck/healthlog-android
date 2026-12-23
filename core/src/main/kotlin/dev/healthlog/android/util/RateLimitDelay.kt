package dev.healthlog.android.util

import java.time.Instant
import java.time.ZoneOffset
import kotlinx.coroutines.delay
import kotlinx.serialization.json.JsonObject

/**
 * How long a `429` asked the client to wait, in seconds: `Retry-After`, else
 * `X-RateLimit-Reset`, else `meta.retryAt` or `meta.retryAfter` of the body.
 */
object RateLimitDelay {
    fun seconds(from: HTTPURLResponse, body: ByteArray?, now: Instant = HLClock.now()): Double? {
        from.value(forHTTPHeaderField = "Retry-After")?.let { raw ->
            val trimmed = raw.trimmingWhitespaces()
            trimmed.toDoubleOrNull()?.takeIf { it.isFinite() && it >= 0 }?.let { return it }
            httpDate(trimmed)?.let { return maxOf(0.0, it.timeIntervalSince(now)) }
        }
        from.value(forHTTPHeaderField = "X-RateLimit-Reset")?.let(::iso8601WithFractional)?.let {
            return maxOf(0.0, it.timeIntervalSince(now))
        }
        return metaDelay(body, now)
    }

    private val months = listOf("Jan", "Feb", "Mar", "Apr", "May", "Jun", "Jul", "Aug", "Sep", "Oct", "Nov", "Dec")
    private val httpDatePattern = Regex("[A-Z][a-z]{2}, (\\d{1,2}) ([A-Z][a-z]{2}) (\\d{4}) (\\d{2}):(\\d{2}):(\\d{2}) GMT")

    /** `Sun, 06 Nov 1994 08:49:37 GMT`, the only form RFC 9110 lets a sender write. */
    internal fun httpDate(raw: String): Instant? {
        val (day, month, year, hour, minute, second) = httpDatePattern.matchEntire(raw)?.destructured ?: return null
        return tryOrNull {
            java.time.LocalDateTime.of(year.toInt(), months.indexOf(month) + 1, day.toInt(), hour.toInt(), minute.toInt(), second.toInt())
                .toInstant(ZoneOffset.UTC)
        }
    }

    private fun metaDelay(body: ByteArray?, now: Instant): Double? {
        if (body == null || body.isEmpty()) return null
        val meta = jsonObject(with = body)?.get("meta") as? JsonObject ?: return null
        meta["retryAt"].stringValue?.let(::iso8601WithFractional)?.let { return maxOf(0.0, it.timeIntervalSince(now)) }
        return meta["retryAfter"].doubleValue?.takeIf { it.isFinite() && it >= 0 }
    }
}

/** Where the retry loop of `APIClient` reads the time and waits. A test puts in a clock that records instead. */
class APIRetryClock(val now: () -> Instant, val sleep: suspend (nanoseconds: Long) -> Unit) {
    companion object {
        val live = APIRetryClock(now = { HLClock.now() }, sleep = { delay(it / 1_000_000) })
    }
}
