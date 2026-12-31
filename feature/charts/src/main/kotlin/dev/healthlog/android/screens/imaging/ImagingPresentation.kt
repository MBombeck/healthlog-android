package dev.healthlog.android.screens.imaging

import androidx.compose.foundation.layout.size
import androidx.compose.runtime.key
import dev.healthlog.android.designsystem.HLRowDetail
import dev.healthlog.android.designsystem.calendarDate
import dev.healthlog.android.models.imaging.ImagingExam
import dev.healthlog.android.models.imaging.ImagingExamDocument
import dev.healthlog.android.models.imaging.ImagingModality
import dev.healthlog.android.screens.documents.DocumentFormat
import dev.healthlog.android.util.Calendar
import dev.healthlog.android.util.CalendarDate
import dev.healthlog.android.util.HLClock
import dev.healthlog.android.util.localized
import java.time.Instant

object ImagingSymbols {
    const val module = "viewfinder"
}

object ImagingPresentation {
    /** The day of the exam, the same in every zone. */
    fun day(exam: ImagingExam): String = DocumentFormat.calendarDate(exam.performedAt)

    fun detail(exam: ImagingExam): String? = HLRowDetail.joined(listOf(day(exam), exam.facility))

    fun visibleDocuments(exam: ImagingExam): List<ImagingExamDocument> = exam.documents.filter { it.isVisible }

    fun fileCount(exam: ImagingExam): String? = visibleDocuments(exam).size.takeIf { it > 0 }?.let { localized("imaging.fileCount %lld", it) }

    /** The kinds the exams are of, in the order of the form. */
    fun kinds(exams: List<ImagingExam>): List<ImagingModality> = ImagingModality.known.filter { exams(exams, of = it).isNotEmpty() }

    /** A kind this app does not know reads as other imaging, and is found under that. */
    fun exams(exams: List<ImagingExam>, of: ImagingModality?): List<ImagingExam> =
        if (of == null) exams else exams.filter { (if (it.modality is ImagingModality.Unrecognized) ImagingModality.Other else it.modality) == of }

    /** Newest first as they came, one group a year, those without a readable day at the end. */
    fun yearGroups(exams: List<ImagingExam>): List<ImagingYearGroup> {
        val (undated, dated) = exams.partition { it.dayKey == null }
        val groups = dated.groupBy { it.dayKey.orEmpty().take(4) }.map { (year, group) -> ImagingYearGroup(year, group) }
        return if (undated.isEmpty()) groups else groups + ImagingYearGroup(ImagingYearGroup.undated, undated)
    }

    fun todayKey(calendar: Calendar = Calendar.current, now: Instant = HLClock.now()): String = CalendarDate.key(forPicked = now, calendar)

    fun pickerRange(calendar: Calendar = Calendar.current, now: Instant = HLClock.now()): ClosedRange<Instant> = CalendarDate.earliestAccepted(calendar)..now
}

data class ImagingYearGroup(val year: String, val exams: List<ImagingExam>) {
    val id: String get() = year
    val title: String get() = if (year == undated) localized("imaging.examsHeading") else year

    companion object {
        const val undated = ""
    }
}

// omitted: day_DocumentImagingLink, documentDate: the exams of a document, on its page
