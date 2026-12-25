package dev.healthlog.android.screens.insights

import dev.healthlog.android.models.DerivedMetricDTO

/** The page of a score a card opens. */
sealed interface InsightsScoreCardDetail {
    data object HealthScore : InsightsScoreCardDetail
    data class Derived(val metric: DerivedMetricDTO) : InsightsScoreCardDetail

    val id: String
        get() = when (this) {
            HealthScore -> "HEALTH_SCORE"
            is Derived -> metric.metric
        }
}
