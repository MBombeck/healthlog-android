package dev.healthlog.android.screens.insights

import dev.healthlog.android.models.MetricKind

/** The pages the insights push. On iOS each link carries its page with it; here the stack of the tab holds the name of the page. */
sealed interface InsightsPageRoute {
    data object Ecg : InsightsPageRoute

    data class EcgRecording(val id: String) : InsightsPageRoute

    /** The variability in the measure the account does not use. */
    data class OtherHRVMeasure(val kind: MetricKind) : InsightsPageRoute

    /** The stages of a night, null for the last one. */
    data class SleepNight(val dateKey: String? = null) : InsightsPageRoute
}
