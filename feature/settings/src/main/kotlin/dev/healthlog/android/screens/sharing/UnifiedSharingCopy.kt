package dev.healthlog.android.screens.sharing

import androidx.compose.foundation.layout.size
import dev.healthlog.android.models.ReportLeafDisplay
import dev.healthlog.android.stores.ReportSelectionStore
import dev.healthlog.android.stores.UnifiedSharingStore
import dev.healthlog.android.util.localized

/** The words of the sharing page, and nothing of its layout. */
object UnifiedSharingCopy {
    /** "12 of 91 selected": how much rides, before the list is opened. */
    fun countSummary(store: UnifiedSharingStore): String = localized("report.selection.count", store.chosen.size, store.offeredLeaves.size)

    fun droppedSummary(store: UnifiedSharingStore): String = named(localized("sharing.unified.dropped", store.droppedForForm.size), store.droppedForForm, store.profile.labels)

    /** The sentence, and under it the names of what it speaks of. */
    private fun named(sentence: String, leaves: List<String>, labels: Map<String, String>): String =
        if (leaves.isEmpty()) sentence else sentence + "\n" + leaves.joinToString(", ") { ReportLeafDisplay.label(it, labels) }

    fun periodLabel(days: Int): String = localized(
        when (days) {
            30 -> "30 days"
            90 -> "90 days"
            180 -> "6 months"
            else -> "1 year"
        },
    )

    fun formTitle(form: UnifiedSharingStore.OutputForm): String = localized("sharing.unified.form.${form.rawValue}.title")

    /** The symbol of a form's row. */
    fun formSymbol(form: UnifiedSharingStore.OutputForm): String = when (form) {
        UnifiedSharingStore.OutputForm.link -> "link"
        UnifiedSharingStore.OutputForm.pdf -> "doc.richtext"
        UnifiedSharingStore.OutputForm.zip -> "archivebox"
        UnifiedSharingStore.OutputForm.fhir -> "curlybraces"
    }

    fun formBody(form: UnifiedSharingStore.OutputForm): String = localized("sharing.unified.form.${form.rawValue}.body")

    /** Before a form is chosen the plain verb, on a locked button. */
    fun actionTitle(form: UnifiedSharingStore.OutputForm?): String = localized(if (form == null) "Share" else "sharing.unified.action.${form.rawValue}")

    /** What the choice has to say about itself. */
    fun noticeText(notice: ReportSelectionStore.Notice, profile: ReportSelectionStore): String {
        val sentence = when (notice) {
            ReportSelectionStore.Notice.RebuiltFromCapabilities -> localized("report.selection.notice.rebuilt")
            is ReportSelectionStore.Notice.DroppedRetiredLeaves -> localized("report.selection.notice.dropped", notice.count)
        }
        return named(sentence, profile.droppedLeaves, profile.labels)
    }
}
