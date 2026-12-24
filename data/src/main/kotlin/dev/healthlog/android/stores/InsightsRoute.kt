package dev.healthlog.android.stores

/** The pages the overview of the insights opens on their stack. */
enum class InsightsRoute {
    /** From the row at its foot. */
    timeline,
}

/** One tap opens it; a second one while it is on its way does not open it twice. */
fun AppRouter.openTimelineFromInsights() {
    if (insightsPath.isEmpty()) insightsPath += InsightsRoute.timeline
}

// omitted: noteTimelineOpening: tells an opening from a change of the layout, which this app does not have
