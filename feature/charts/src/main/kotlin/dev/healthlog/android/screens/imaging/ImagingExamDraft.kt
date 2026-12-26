package dev.healthlog.android.screens.imaging

import androidx.compose.foundation.layout.size
import androidx.compose.runtime.key
import dev.healthlog.android.models.documents.DocumentStoredFile
import dev.healthlog.android.models.imaging.ImagingExam
import dev.healthlog.android.models.imaging.ImagingExamCreate
import dev.healthlog.android.models.imaging.ImagingExamPatch
import dev.healthlog.android.models.imaging.ImagingModality
import dev.healthlog.android.models.imaging.ImagingSide
import dev.healthlog.android.models.imaging.ImagingTextLimit
import dev.healthlog.android.repositories.DocumentsRepository
import dev.healthlog.android.util.Calendar
import dev.healthlog.android.util.CalendarDate
import dev.healthlog.android.util.DateOnlyInput
import dev.healthlog.android.util.HLClock
import dev.healthlog.android.util.tryOrNull
import java.time.Instant

/** What the form holds. */
data class ImagingExamDraft(
    val modality: ImagingModality?,
    /** Noon of the day in the zone of the form. */
    val day: Instant,
    val side: ImagingSide? = null,
    val bodyPart: String = "",
    val facility: String = "",
    val requestingDoctor: String = "",
    val conclusion: String = "",
    val documentIds: List<String> = emptyList(),
) {
    constructor(exam: ImagingExam?, calendar: Calendar = Calendar.current, now: Instant = HLClock.now()) : this(
        modality = exam?.modality,
        day = exam?.localDay(calendar) ?: CalendarDate.localDay(ImagingPresentation.todayKey(calendar, now), calendar) ?: now,
        side = exam?.side,
        bodyPart = exam?.bodyPart.orEmpty(),
        facility = exam?.facility.orEmpty(),
        requestingDoctor = exam?.requestingDoctor.orEmpty(),
        conclusion = exam?.conclusion.orEmpty(),
        documentIds = exam?.documents.orEmpty().map { it.id },
    )

    fun dayKey(calendar: Calendar = Calendar.current): String = CalendarDate.key(forPicked = day, calendar)

    val canSave: Boolean get() = modality != null

    fun link(id: String): ImagingExamDraft = if (id in documentIds || documentIds.size >= ImagingTextLimit.documents) this else copy(documentIds = documentIds + id)

    fun unlink(id: String): ImagingExamDraft = copy(documentIds = documentIds - id)

    fun createBody(calendar: Calendar = Calendar.current, dateOnly: Boolean = DateOnlyInput.isOpen()): ImagingExamCreate? = modality?.let {
        ImagingExamCreate(it, dayKey(calendar), side, bodyPart, facility, requestingDoctor, conclusion, documentIds, dateOnly)
    }

    fun patch(`for`: ImagingExam, calendar: Calendar = Calendar.current, dateOnly: Boolean = DateOnlyInput.isOpen()): ImagingExamPatch? = modality?.let {
        ImagingExamPatch(`for`, it, dayKey(calendar), side, bodyPart, facility, requestingDoctor, conclusion, documentIds, dateOnly)
    }

    companion object {
        fun capped(text: String, at: Int): String = text.take(at)
    }
}

/** The files this sheet put into the vault. Those the exam does not keep go to its trash again. */
data class ImagingSheetUploads(val created: List<String> = emptyList()) {
    val isEmpty: Boolean get() = created.isEmpty()

    /** One that was in the vault before stays out of it: it belongs to something else. */
    fun note(file: DocumentStoredFile): ImagingSheetUploads = if (!file.isNew || file.id in created) this else copy(created = created + file.id)

    fun leftBehind(keeping: List<String>): List<String> = created - keeping.toSet()

    companion object {
        /** The ones that are gone. A failure leaves that file in the vault and does not stop the next. */
        suspend fun trash(ids: List<String>, using: DocumentsRepository): List<String> = ids.filter { id -> tryOrNull { using.delete(id) } == true }
    }
}
