package dev.healthlog.android.screens.dashboard

/** What the tiles show while there is no summary: a failed read ends the skeleton, and a summary, also an old one, always wins. */
enum class DashboardMetricsSectionState {
    content,

    /** No skeleton and no card: the banner at the top carries the failure and its retry. */
    error,
    skeleton,
    ;

    companion object {
        /** [isLoading] after an error is a retry and shows the skeleton again. */
        fun resolve(hasSummary: Boolean, hasError: Boolean, isLoading: Boolean): DashboardMetricsSectionState = when {
            hasSummary -> content
            hasError && !isLoading -> error
            else -> skeleton
        }
    }
}
