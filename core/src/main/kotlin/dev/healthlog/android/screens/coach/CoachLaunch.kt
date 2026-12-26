package dev.healthlog.android.screens.coach

import dev.healthlog.android.services.ai.CoachLaunchScope
import java.util.UUID

/** One opening of the coach: the question a page puts into its field, and what the first answer is about. */
data class CoachLaunch(val seed: String? = null, val scope: CoachLaunchScope? = null, val id: UUID = UUID.randomUUID()) {
    companion object {
        /** A link asks for the coach. What is already open keeps its question. */
        fun fromLink(open: CoachLaunch?): CoachLaunch = open ?: CoachLaunch()
    }
}

// inlined: init: the pair of a correlation makes its own, CorrelationPair.coachLaunch
