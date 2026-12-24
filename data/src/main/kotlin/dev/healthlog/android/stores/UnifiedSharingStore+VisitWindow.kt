package dev.healthlog.android.stores

import dev.healthlog.android.models.HealthRecordExportRequest
import dev.healthlog.android.models.ReportWindow

// The page that shares the record, opened from the next visit with the days of
// that visit. They are a preset and no second period: they go along with every
// form that can carry a range and leave the days of the saved profile alone.
// FHIR carries none, so choosing it drops the preset rather than making a file of
// another stretch than the one on the page. Choosing a period does the same.

/** The forms whose request carries the days. */
fun UnifiedSharingStore.Companion.formTakesWindow(form: UnifiedSharingStore.OutputForm): Boolean = form != UnifiedSharingStore.OutputForm.fhir

/** Not taken for a form that cannot carry it, and kept while none is chosen. */
fun UnifiedSharingStore.presetWindow(window: ReportWindow?) {
    this.window = window.takeIf { outputForm?.let(UnifiedSharingStore::formTakesWindow) ?: true }
}

/** The choice of a period ends the preset. */
fun UnifiedSharingStore.chooseLookBack(days: Int) {
    window = null
    periodDays = days
}

/** The preset as instants, stopped at now. */
val UnifiedSharingStore.windowInterval: ReportWindow.Interval?
    get() = window?.interval(calendar.timeZone, now = now())

/** `range` of the export: the preset when there is one, else the period. */
val UnifiedSharingStore.exportRange: HealthRecordExportRequest.Range
    get() = window?.exportRange(calendar.timeZone, now = now()) ?: HealthRecordExportRequest.Range(days = periodDays)
