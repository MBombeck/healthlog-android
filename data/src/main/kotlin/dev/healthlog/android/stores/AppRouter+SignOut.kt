package dev.healthlog.android.stores

/** Whoever signs in next begins on the home page. */
fun AppRouter.resetNavigationForSignOut() {
    selectedTab = AppRouter.TabIdentifier.home
    homePath.clear()
    medsPath.clear()
    insightsPath.clear()
    morePath.clear()
    timeline.reset()
    pendingMedicationLanding = null
    moduleOffNotice = null
    consumeMeasurePrefillKind()
    consumePendingInsightsMetric()
}
