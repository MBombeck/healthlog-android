package dev.healthlog.android.services

/** How long an answer that comes piece by piece may take. In seconds. */
data class CoachStreamTimeoutPolicy(
    /** Without a new piece. Every piece starts it again. */
    val inactivityTimeout: Double,
    /** In all, whatever comes. */
    val overallCeiling: Double,
) {
    companion object {
        /** A model may think for two minutes. */
        val coachStream = CoachStreamTimeoutPolicy(inactivityTimeout = 120.0, overallCeiling = 600.0)

        /** What every other request gets. */
        val patient = CoachStreamTimeoutPolicy(inactivityTimeout = 20.0, overallCeiling = 60.0)
    }
}
