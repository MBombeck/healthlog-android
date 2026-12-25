package dev.healthlog.android.screens.insights

import dev.healthlog.android.util.localized

/** What the strip says as long as it does not know which metrics there are. */
object InsightsAvailabilityStatement {
    enum class Resolution {
        /** The answer is still out. */
        pending,
        resolved,

        /** Refused, failed or broken off: nothing is known. */
        unresolved,
    }

    enum class Statement(val key: String) {
        loading("insights.availability.loading"),
        unavailable("insights.availability.unavailable"),
        ;

        val text: String get() = localized(key)
    }

    /** Null says nothing. A strip with a metric needs no word, and an account without any reading is no failure. */
    fun statement(`for`: Resolution, latchedKindsAreEmpty: Boolean): Statement? = when {
        !latchedKindsAreEmpty -> null
        `for` == Resolution.pending -> Statement.loading
        `for` == Resolution.unresolved -> Statement.unavailable
        else -> null
    }
}

// inlined: text: Statement.text
