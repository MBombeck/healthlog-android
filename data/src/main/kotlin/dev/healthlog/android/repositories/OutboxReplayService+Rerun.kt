package dev.healthlog.android.repositories

import dev.healthlog.android.util.addingTimeInterval
import dev.healthlog.android.util.timeIntervalSince
import java.time.Instant
import java.util.UUID
import kotlin.math.pow
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/** The replay wakes itself when rows only wait for time. */
class OutboxRerunState {
    internal var task: Job? = null

    /** Passes of its own in a row. */
    internal var streak = 0
    internal var failedThisPass = false

    /** The rows whose attempt was counted in this pass. Only they can be given up at its end. */
    internal val countedThisPass = mutableSetOf<UUID>()
    internal var triggerTurnedAway = false
}

/** Then it waits for someone from outside. */
internal val OutboxReplayService.Companion.maxRerunsInARow: Int
    get() = 5

internal fun OutboxReplayService.armRerunIfWaiting(after: List<OutboxQueue.Operation>, currentUser: String?, generation: Long) {
    val failed = rerun.failedThisPass
    rerun.failedThisPass = false
    val sleep = rerunSleep ?: return
    if (!isCurrentRun(generation)) return
    rerun.task?.cancel()
    rerun.task = null
    val now = clock()
    if (rerun.streak >= OutboxReplayService.maxRerunsInARow) return
    val wake = nextSendInstant(after, currentUser, failed, now) ?: return
    val floor = if (rerun.streak == 0) 1.0 else attemptBackoff * 2.0.pow(rerun.streak)
    val delay = maxOf(wake.timeIntervalSince(now), floor)
    rerun.task = tasks.launch {
        sleep(delay)
        rerun.task = null
        rerun.streak += 1
        // Its own coroutine: a later wake-up may cancel this one, never the pass.
        tasks.launch { runGuardedPass() }
    }
}

/** When the first waiting row of the account may go again. Null when none waits for time alone. */
private fun OutboxReplayService.nextSendInstant(
    snapshot: List<OutboxQueue.Operation>,
    currentUser: String?,
    failedThisPass: Boolean,
    now: Instant,
): Instant? {
    val hold = rateLimit.holdUntil?.takeIf { it > now }
    val candidates = snapshot.filter { it.belongs(to = currentUser) && OutboxHoldReason.of(parkedMarker = it.lastError) == null }
        .mapNotNull { it.lastAttemptAt?.addingTimeInterval(pauseAfterAnAttempt(it))?.takeIf { free -> free > now } }
        .toMutableList()
    if (failedThisPass) candidates += now.addingTimeInterval(attemptBackoff)
    val earliest = candidates.minOrNull() ?: return hold
    return if (hold != null && hold > earliest) hold else earliest
}

// omitted: armedRerun: a test reads `rerun.task`
