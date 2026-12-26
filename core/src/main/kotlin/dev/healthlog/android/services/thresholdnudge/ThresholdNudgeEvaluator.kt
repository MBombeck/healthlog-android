package dev.healthlog.android.services.thresholdnudge

import dev.healthlog.android.models.labs.LabRangeStatus
import dev.healthlog.android.models.labs.LabResultDTO

/**
 * Whether a reading that was just recorded is worth a notice. Only the server's
 * verdict and the bounds that came with it count; the app has no idea of its own
 * of what is normal. Off by default, silent while the server itself holds the
 * account in Rest Mode, and once for a value that stays out of its range.
 */
object ThresholdNudgeEvaluator {
    enum class SuppressReason {
        optedOut,

        /** Says nothing to the person: no notice is no all-clear. */
        inRange,

        /** The server could not judge it, or sent no bound. */
        noRange,
        serverEscalated,
        debounced,
    }

    sealed interface Decision {
        data class Nudge(val content: ThresholdNudgeContent) : Decision
        data class Suppress(val reason: SuppressReason) : Decision
    }

    fun evaluate(lab: LabResultDTO, isOptedIn: Boolean, serverHasEscalated: Boolean, alreadyNudgedForBreach: Boolean): Decision {
        if (!isOptedIn) return Decision.Suppress(SuppressReason.optedOut)
        if (serverHasEscalated) return Decision.Suppress(SuppressReason.serverEscalated)
        when (lab.rangeStatus) {
            LabRangeStatus.inRange -> return Decision.Suppress(SuppressReason.inRange)
            LabRangeStatus.unknown -> return Decision.Suppress(SuppressReason.noRange)
            LabRangeStatus.below, LabRangeStatus.above -> Unit
        }
        // Out of a range without a bound: nothing that could be stated.
        if (ThresholdNudgeContent.boundedValue(lab) == null) return Decision.Suppress(SuppressReason.noRange)
        if (alreadyNudgedForBreach) return Decision.Suppress(SuppressReason.debounced)
        return Decision.Nudge(ThresholdNudgeContent(lab))
    }

    /** The marker and the side it is out on. From too high to too low is something new. Null when it is not out. */
    fun debounceKey(`for`: LabResultDTO): String? {
        val direction = when (`for`.rangeStatus) {
            LabRangeStatus.below -> "below"
            LabRangeStatus.above -> "above"
            LabRangeStatus.inRange, LabRangeStatus.unknown -> return null
        }
        return marker(`for`)?.let { "$it#$direction" }
    }

    /** The marker of the catalogue, else the name. */
    fun marker(of: LabResultDTO): String? = (of.biomarkerId ?: of.analyte.lowercase()).ifEmpty { null }
}
