package dev.healthlog.android.repositories

import dev.healthlog.android.services.HLLog
import dev.healthlog.android.util.HLError
import dev.healthlog.android.util.addingTimeInterval
import java.time.Instant
import kotlin.math.ceil
import kotlin.math.pow

/** What the replay remembers of the limits of the server, as long as the process lives. */
class OutboxRateLimitState {
    /** Nothing is sent before. */
    internal var holdUntil: Instant? = null
    internal var consecutive = 0
    internal var passStartedAt: Instant? = null

    /** Seconds this pass has waited already. */
    internal var pausedThisPass = 0.0
}

/** Seconds a pass waits in all. A longer wait is left to the next one. */
internal val OutboxReplayService.Companion.rateLimitPauseBudget: Double
    get() = 60.0
internal val OutboxReplayService.Companion.rateLimitFallbackBase: Double
    get() = 30.0
internal val OutboxReplayService.Companion.rateLimitFallbackCeiling: Double
    get() = 600.0
internal val OutboxReplayService.Companion.rateLimitHoldCeiling: Double
    get() = 3600.0

internal fun OutboxReplayService.isRateLimitHeld(now: Instant): Boolean = rateLimit.holdUntil?.let { now < it } ?: false

/** Waits a 429 out and sends the same row again, while the pass has time left for it. */
internal suspend fun <Value> OutboxReplayService.pausingOnRateLimit(
    op: OutboxQueue.Operation,
    passStartedAt: Instant,
    dispatch: suspend () -> Value,
): Value {
    if (rateLimit.passStartedAt != passStartedAt) {
        rateLimit.passStartedAt = passStartedAt
        rateLimit.pausedThisPass = 0.0
    }
    while (true) {
        try {
            return dispatch().also { rateLimit.consecutive = 0 }
        } catch (error: HLError.RateLimited) {
            rateLimit.consecutive += 1
            val wait = rateLimitWait(error.retryAfter)
            if (rateLimit.pausedThisPass + wait > OutboxReplayService.rateLimitPauseBudget) throw HLError.RateLimited(retryAfter = wait)
            rateLimit.pausedThisPass += wait
            HLLog.outbox.info("Op ${op.kind.rawValue} rate-limited, pausing ${ceil(wait).toInt()}s")
            pause(wait)
        }
    }
}

/** Too long to wait for here. Nothing about the row changes: a limit is never the write's fault. */
internal fun OutboxReplayService.onRateLimited(op: OutboxQueue.Operation, retryAfter: Double?) {
    val wait = rateLimitWait(retryAfter)
    rateLimit.holdUntil = clock().addingTimeInterval(wait)
    HLLog.outbox.warning("Op ${op.kind.rawValue} rate-limited, replay holds ${ceil(wait).toInt()}s, attempt not counted")
}

internal val OutboxReplayService.Companion.serverKeyMismatchHold: Double
    get() = 15.0 * 60

/** The server cannot read its data until its operator puts the key right. */
internal fun OutboxReplayService.onServerKeyMismatch(op: OutboxQueue.Operation) {
    rateLimit.holdUntil = clock().addingTimeInterval(OutboxReplayService.serverKeyMismatchHold)
    HLLog.outbox.warning("Op ${op.kind.rawValue} server key mismatch, replay holds, attempt not counted")
}

/** What the server says, between a second and an hour. Without a word: half a minute, doubled each time. */
internal fun OutboxReplayService.rateLimitWait(retryAfter: Double?): Double {
    if (retryAfter != null && retryAfter.isFinite()) return retryAfter.coerceIn(1.0, OutboxReplayService.rateLimitHoldCeiling)
    val exponent = (rateLimit.consecutive - 1).coerceIn(0, 10)
    return minOf(OutboxReplayService.rateLimitFallbackBase * 2.0.pow(exponent), OutboxReplayService.rateLimitFallbackCeiling)
}

// omitted: OutboxReplayPause, sleep: `pause` in the constructor
