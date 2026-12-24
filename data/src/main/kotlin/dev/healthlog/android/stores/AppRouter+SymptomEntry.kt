package dev.healthlog.android.stores

/** Back to the first page, where the quick entry of a symptom lies on its stack. */
fun AppRouter.requestSymptomQuickEntry() {
    selectedTab = AppRouter.TabIdentifier.home
    homePath.clear()
    symptomQuickEntryRequestCount += 1
}
