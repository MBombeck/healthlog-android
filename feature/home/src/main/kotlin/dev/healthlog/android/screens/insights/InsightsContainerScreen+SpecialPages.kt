package dev.healthlog.android.screens.insights

import dev.healthlog.android.stores.AppRouter

/** Takes the page the router keeps for the insights, and lets one without data in once its source has answered. */
internal fun InsightsPagerModel.stageDeepLink(router: AppRouter, ordering: InsightsOrdering) {
    stageInsightsMetricIfRequested(router, live = ordering.liveOrderedSelections)
    applyAdmittedSpecialTarget(ordering)
}

/** The source of a page answered: a link that waited for it can be shown. */
internal fun InsightsPagerModel.settleSpecial(page: InsightsSpecialPage, ordering: InsightsOrdering) {
    markSpecialSettled(page)
    applyAdmittedSpecialTarget(ordering)
}

private fun InsightsPagerModel.applyAdmittedSpecialTarget(ordering: InsightsOrdering) {
    if (admitStagedSpecialIfSettled()) tryApplyStagedMetric(live = ordering.liveOrderedSelections)
}

// inlined: specialPage: the shell brings these pages, they live in other modules
// inlined: InsightsMoodPage, InsightsMedicationsPage, InsightsEcgPage: InsightsDestinations.kt, each page comes from its own module
// inlined: insights.page.mood, insights.page.medications, insights.page.ecg: the tag of PagerPage in InsightsContainerScreen.kt
// omitted: InsightsWorkoutsPage, insights.page.workouts: the page comes with the area of the workouts
