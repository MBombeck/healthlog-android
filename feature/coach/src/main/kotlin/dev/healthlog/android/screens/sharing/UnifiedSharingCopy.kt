package dev.healthlog.android.screens.sharing

import dev.healthlog.android.designsystem.HLDateFormat
import dev.healthlog.android.models.EncounterDTO
import dev.healthlog.android.models.ReportLeafDisplay
import dev.healthlog.android.stores.ReportSelectionStore
import dev.healthlog.android.stores.ReportVisit
import dev.healthlog.android.stores.UnifiedSharingStore
import dev.healthlog.android.util.localized
import dev.healthlog.android.util.trimmingWhitespacesAndNewlines

/** Every word of the sharing page, without any of its layout. */
object UnifiedSharingCopy {
    fun countSummary(store: UnifiedSharingStore): String = localized("report.selection.count", store.chosen.size, store.offeredLeaves.size)

    fun droppedSummary(store: UnifiedSharingStore): String = named(localized("sharing.unified.dropped", store.droppedForForm.size), store.droppedForForm, store.profile.labels)

    /** The sentence, and under it the names of what it speaks of. */
    private fun named(sentence: String, leaves: List<String>, labels: Map<String, String>): String =
        if (leaves.isEmpty()) sentence else sentence + "\n" + leaves.joinToString(", ") { ReportLeafDisplay.label(`for` = it, labels = labels) }

    fun periodLabel(days: Int): String = localized(
        when (days) {
            30 -> "30 days"
            90 -> "90 days"
            180 -> "6 months"
            else -> "1 year"
        },
    )

    fun formTitle(form: UnifiedSharingStore.OutputForm): String = localized(
        when (form) {
            UnifiedSharingStore.OutputForm.link -> "sharing.unified.form.link.title"
            UnifiedSharingStore.OutputForm.pdf -> "sharing.unified.form.pdf.title"
            UnifiedSharingStore.OutputForm.zip -> "sharing.unified.form.zip.title"
            UnifiedSharingStore.OutputForm.fhir -> "sharing.unified.form.fhir.title"
        },
    )

    fun formSymbol(form: UnifiedSharingStore.OutputForm): String = when (form) {
        UnifiedSharingStore.OutputForm.link -> "link"
        UnifiedSharingStore.OutputForm.pdf -> "doc.richtext"
        UnifiedSharingStore.OutputForm.zip -> "archivebox"
        UnifiedSharingStore.OutputForm.fhir -> "curlybraces"
    }

    fun formBody(form: UnifiedSharingStore.OutputForm): String = localized(
        when (form) {
            UnifiedSharingStore.OutputForm.link -> "sharing.unified.form.link.body"
            UnifiedSharingStore.OutputForm.pdf -> "sharing.unified.form.pdf.body"
            UnifiedSharingStore.OutputForm.zip -> "sharing.unified.form.zip.body"
            UnifiedSharingStore.OutputForm.fhir -> "sharing.unified.form.fhir.body"
        },
    )

    /** Before a form is chosen the plain verb, on a button that rests. */
    fun actionTitle(form: UnifiedSharingStore.OutputForm?): String = localized(
        when (form) {
            null -> "Share"
            UnifiedSharingStore.OutputForm.link -> "sharing.unified.action.link"
            UnifiedSharingStore.OutputForm.pdf -> "sharing.unified.action.pdf"
            UnifiedSharingStore.OutputForm.zip -> "sharing.unified.action.zip"
            UnifiedSharingStore.OutputForm.fhir -> "sharing.unified.action.fhir"
        },
    )

    fun noticeText(notice: ReportSelectionStore.Notice, profile: ReportSelectionStore): String = named(
        when (notice) {
            ReportSelectionStore.Notice.RebuiltFromCapabilities -> localized("report.selection.notice.rebuilt")
            is ReportSelectionStore.Notice.DroppedRetiredLeaves -> localized("report.selection.notice.dropped", notice.count)
        },
        profile.droppedLeaves, profile.labels,
    )

    /** When and where. */
    fun visitTitle(visit: ReportVisit?): String =
        if (visit == null) "" else listOfNotNull(HLDateFormat.dateTime(visit.occurredAt), practiceLine(visit.practitioner)).joinToString(", ")

    /** From `NextVisitFormat`: the practice, or the doctor where it has none, and the specialty. */
    private fun practiceLine(practitioner: EncounterDTO.Practitioner?): String? =
        listOfNotNull(listOf(practitioner?.practice, practitioner?.name).firstNotNullOfOrNull(::written), written(practitioner?.specialty)).joinToString(", ").ifEmpty { null }

    private fun written(text: String?): String? = text?.trimmingWhitespacesAndNewlines()?.ifEmpty { null }
}
