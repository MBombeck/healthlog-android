package dev.healthlog.android.models

/** The codes with which the server refuses a selection for the health score. */
object HealthScoreConfigErrorCode {
    const val tooNarrow = "health_score_config.too_narrow"
    const val invalid = "health_score_config.invalid"
}

// omitted: HealthScoreBreadthReason, HealthScoreConfig, HealthScoreConfigPatchDTO, changedAt, excludedPillars: choosing the pillars of the health score, with the settings
// omitted: hasSelection, measuredPhysiologicalDomainRequired, noPillarsSelected, pillars, rawValue: choosing the pillars of the health score, with the settings
// omitted: threeDomainsRequired, unknown, updatedAt, version: choosing the pillars of the health score, with the settings
