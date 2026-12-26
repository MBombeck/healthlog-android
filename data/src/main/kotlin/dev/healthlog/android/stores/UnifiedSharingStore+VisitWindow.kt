package dev.healthlog.android.stores

import dev.healthlog.android.models.EncounterDTO
import dev.healthlog.android.models.HealthRecordExportRequest
import dev.healthlog.android.models.ReportWindow
import dev.healthlog.android.models.VisitQuestionsContract
import dev.healthlog.android.util.HLError
import java.time.Instant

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

/** Whether the report can print the questions of a visit at all. */
internal val UnifiedSharingStore.offersVisitQuestions: Boolean
    get() = areVisitQuestionsOpen() && VisitQuestionsContract.reportLeaf in offeredLeaves

/** Ticks the questions of the visit the report was opened from, once the choices are known. Shown ticked, so they can be taken out like any other entry. */
fun UnifiedSharingStore.offerVisitQuestions(of: EncounterDTO) {
    if (!offersVisitQuestions) return
    reportVisits = listOf(ReportVisit(of))
    reportVisitID = of.id
    if (!isChosen(VisitQuestionsContract.reportLeaf)) toggle(VisitQuestionsContract.reportLeaf)
}

/** The booked visits with open questions. Without one chosen the soonest stands; the one the report was opened from stays. */
fun UnifiedSharingStore.takeReportVisits(visits: List<EncounterDTO>) {
    val chosen = reportVisits.firstOrNull { it.id == reportVisitID }
    val found = visits.filter { it.hasOpenQuestions }.map(::ReportVisit)
    reportVisits = if (chosen != null && found.none { it.id == chosen.id }) listOf(chosen) + found else found
    if (chosen == null) reportVisitID = found.firstOrNull()?.id
}

/**
 * `encounterId` of a report and of a link: the visit whose open questions go in,
 * whatever the period is. Without it the server takes the visits of the period's
 * last day, which is today.
 */
val UnifiedSharingStore.visitQuestionsEncounterID: String?
    get() = reportVisitID.takeIf { offersVisitQuestions && isChosen(VisitQuestionsContract.reportLeaf) }

/** True when the server refused because the visit is gone. It leaves the choice, so the next try does not meet the same answer. */
internal fun UnifiedSharingStore.dropsReportVisit(after: Throwable): Boolean {
    val code = (after as? HLError.Server)?.code
    if (code != "export.encounter.unknown" && code != "share-link.encounter.unknown") return false
    reportVisits = reportVisits.filter { it.id != reportVisitID }
    reportVisitID = reportVisits.firstOrNull()?.id
    return true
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

/** A booked visit whose open questions a report can print. The page words it from its time and its practice. */
data class ReportVisit(val id: String, val occurredAt: Instant, val practitioner: EncounterDTO.Practitioner?) {
    constructor(visit: EncounterDTO) : this(id = visit.id, occurredAt = visit.occurredAt, practitioner = visit.practitioner)
}

// inlined: title: the page that offers the visit, the formats of a date are in :designsystem
