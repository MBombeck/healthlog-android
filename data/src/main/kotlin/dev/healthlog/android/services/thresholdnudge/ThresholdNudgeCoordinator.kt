package dev.healthlog.android.services.thresholdnudge

import dev.healthlog.android.models.HealthScore
import dev.healthlog.android.models.labs.LabRangeStatus
import dev.healthlog.android.models.labs.LabResultDTO
import dev.healthlog.android.stores.HealthScoreStore
import dev.healthlog.android.stores.LocalReminders

/** Asks [ThresholdNudgeEvaluator] about a reading that was just stored, and says it once. */
class ThresholdNudgeCoordinator(
    private val isOptedIn: () -> Boolean,
    private val serverHasEscalated: (LabResultDTO) -> Boolean,
    private val isDebounced: (String) -> Boolean,
    private val recordNudge: (String) -> Unit,
    private val clearDebounce: (String) -> Unit,
    /** False when the phone does not show it. */
    private val schedule: (ThresholdNudgeContent, String) -> Boolean,
) {
    fun handleCreatedLab(lab: LabResultDTO): ThresholdNudgeEvaluator.Decision {
        // Back in the range: the next one out of it is news again. Nobody is told that all is well.
        if (lab.rangeStatus == LabRangeStatus.inRange) {
            ThresholdNudgeEvaluator.marker(lab)?.let { marker ->
                clearDebounce("$marker#below")
                clearDebounce("$marker#above")
            }
        }
        val key = ThresholdNudgeEvaluator.debounceKey(lab)
        val decision = ThresholdNudgeEvaluator.evaluate(
            lab, isOptedIn = isOptedIn(), serverHasEscalated = serverHasEscalated(lab), alreadyNudgedForBreach = key?.let(isDebounced) ?: false,
        )
        if (decision is ThresholdNudgeEvaluator.Decision.Nudge && key != null) {
            // First, so a second reading at the same moment finds it.
            recordNudge(key)
            schedule(decision.content, key)
        }
        return decision
    }

    companion object {
        /** The server's own flag. A score that is not loaded, or an older server, holds nothing back. */
        fun serverHasEscalated(score: HealthScore?): Boolean = score?.activeRestMode != null

        fun live(notifications: LocalReminders, healthScoreStore: HealthScoreStore): ThresholdNudgeCoordinator = ThresholdNudgeCoordinator(
            isOptedIn = { ThresholdNudgePrefStore.isEnabled() },
            serverHasEscalated = { serverHasEscalated(healthScoreStore.score) },
            isDebounced = { ThresholdNudgeDebounceStore.isDebounced(it) },
            recordNudge = { ThresholdNudgeDebounceStore.recordNudge(it) },
            clearDebounce = { ThresholdNudgeDebounceStore.clear(it) },
            schedule = notifications::sayOutOfRange,
        )
    }
}
