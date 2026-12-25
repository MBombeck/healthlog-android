package dev.healthlog.android.stores

/** The pages the overview of the insights opens on their stack. */
enum class InsightsRoute {
    /** From the row at its foot. */
    timeline,
}

/** One tap opens it; a second one while it is on its way does not open it twice. */
fun AppRouter.openTimelineFromInsights() {
    if (insightsPath.isNotEmpty()) return
    timeline.noteOpened()
    insightsPath += InsightsRoute.timeline
}

/** The row under More. */
fun AppRouter.openTimelineFromMore() {
    if (morePath.isNotEmpty()) return
    timeline.noteOpened()
    morePath += MoreRoute.timeline
}

// inlined: noteTimelineOpening: openTimelineFromMore, there is no change of the layout to tell an opening from
