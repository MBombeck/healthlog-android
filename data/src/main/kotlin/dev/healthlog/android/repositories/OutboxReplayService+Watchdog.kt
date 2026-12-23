package dev.healthlog.android.repositories

import dev.healthlog.android.services.HLLog
import dev.healthlog.android.util.timeIntervalSince
import java.time.Instant

/** Ten minutes, far more than a real pass takes. After that a new one may begin. */
val OutboxReplayService.Companion.defaultRunWatchdogTimeout: Double
    get() = 10.0 * 60

/** Attempts of a row before it is held back. */
val OutboxReplayService.Companion.defaultMaxAttempts: Int
    get() = 8

/** Null while a healthy pass runs. */
internal fun OutboxReplayService.beginRun(): Long? {
    val now = clock()
    val started = runStartedAt
    if (isRunning && started != null) {
        val age = now.timeIntervalSince(started)
        if (age < runWatchdogTimeout) {
            HLLog.outbox.notice("Outbox replay trigger skipped: pass $runGeneration running ${age.toInt()}s in $runPhase")
            return null
        }
        HLLog.outbox.error("Outbox replay pass $runGeneration stuck ${age.toInt()}s in $runPhase: watchdog starts a new pass")
    }
    runGeneration += 1
    isRunning = true
    runStartedAt = now
    runPhase = "start"
    HLLog.outbox.notice("Outbox replay pass $runGeneration begins")
    return runGeneration
}

/** Only the pass that still counts gives the guard back. */
internal fun OutboxReplayService.endRun(generation: Long, startedAt: Instant) {
    val seconds = clock().timeIntervalSince(startedAt).toInt()
    if (!isCurrentRun(generation)) {
        HLLog.outbox.notice("Outbox replay pass $generation returned after ${seconds}s, superseded by $runGeneration")
        return
    }
    isRunning = false
    runStartedAt = null
    runPhase = "idle"
    HLLog.outbox.notice("Outbox replay pass $generation ended after ${seconds}s")
}

internal fun OutboxReplayService.isCurrentRun(generation: Long): Boolean = generation == runGeneration

internal suspend fun OutboxReplayService.finishPass(generation: Long, now: Instant) {
    if (!isCurrentRun(generation)) return
    runPhase = "dead-letter sweep"
    sweepDeadLetters(now)
}

// omitted: requeueOverBudgetRowsOnce, updatePathRequeueKey: the way up from iOS 1.2
