package dev.healthlog.android.models

/** The coach proposes to measure something regularly. It comes in the middle of an answer or from a list. */
data class CoachCadenceSuggestion(
    val id: String,
    /** The only name the answer to it carries. */
    val cadenceId: String,
    /** Null for one that is not about a reading. */
    val measurementType: String?,
    /** A key of the catalogue, no prose. */
    val label: String,
)
