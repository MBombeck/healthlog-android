package dev.healthlog.android.screens.imaging

import dev.healthlog.android.models.documents.DocumentKind
import dev.healthlog.android.models.documents.DocumentOperationError
import dev.healthlog.android.models.documents.DocumentStoredFile
import dev.healthlog.android.models.documents.DocumentUploadError
import dev.healthlog.android.models.documents.InboundDocument
import dev.healthlog.android.models.imaging.ImagingExam
import dev.healthlog.android.models.imaging.ImagingExamDocument
import dev.healthlog.android.models.imaging.ImagingModality
import dev.healthlog.android.models.imaging.ImagingSide
import dev.healthlog.android.models.imaging.ImagingTextLimit
import dev.healthlog.android.models.records.RecordPatchField
import dev.healthlog.android.screens.ScreensTest
import dev.healthlog.android.util.Calendar
import dev.healthlog.android.util.HLError
import dev.healthlog.android.util.hlJson
import dev.healthlog.android.util.localized
import java.time.LocalDateTime
import java.time.ZoneId
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The form of an exam, the list by year, and the files a sheet leaves behind. */
class ImagingExamDraftTests : ScreensTest() {
    private fun exam(id: String, day: String) = ImagingExam(id = id, modality = ImagingModality.Mri, performedAt = "${day}T12:00:00.000Z")

    // MARK: - The day

    @Test
    fun `the day that was picked goes out, wherever the phone is`() {
        for (zone in listOf("America/Los_Angeles", "Pacific/Auckland")) {
            val calendar = Calendar(ZoneId.of(zone))
            val stored = exam("ex", "2026-11-02")
            val draft = ImagingExamDraft(stored, calendar).copy(day = LocalDateTime.of(2026, 11, 5, 12, 0).atZone(calendar.timeZone).toInstant())
            assertEquals("2026-11-05", draft.createBody(calendar, dateOnly = true)!!.performedAt)
            assertEquals("2026-11-05T00:00:00.000Z", draft.createBody(calendar, dateOnly = false)!!.performedAt)
            assertEquals(RecordPatchField.Set("2026-11-05"), draft.patch(`for` = stored, calendar, dateOnly = true)!!.performedAt)
            assertEquals(RecordPatchField.Set("2026-11-05T00:00:00.000Z"), draft.patch(`for` = stored, calendar, dateOnly = false)!!.performedAt)
            val untouched = ImagingExamDraft(stored, calendar)
            assertEquals("2026-11-02", untouched.dayKey(calendar))
            assertTrue(untouched.patch(`for` = stored, calendar, dateOnly = true)!!.isEmpty)
        }
    }

    // MARK: - The filter

    @Test
    fun `the list offers the kinds it has, and an unknown one under other imaging`() {
        fun exam(id: String, wire: String) = exam(id, "2026-11-02").copy(modality = ImagingModality.of(wire))
        val exams = listOf(exam("a", "X_RAY"), exam("b", "PET"), exam("c", "MRI"), exam("d", "OTHER"))
        assertEquals(listOf(ImagingModality.Mri, ImagingModality.XRay, ImagingModality.Other), ImagingPresentation.kinds(exams))
        assertEquals(listOf("b", "d"), ImagingPresentation.exams(exams, of = ImagingModality.Other).map { it.id })
        assertEquals(exams, ImagingPresentation.exams(exams, of = null))
    }

    // MARK: - The form

    @Test
    fun `a new exam needs its kind and nothing else`() {
        val empty = ImagingExamDraft(null)
        assertFalse(empty.canSave)
        assertNull(empty.createBody())
        assertTrue(empty.copy(modality = ImagingModality.Ct).canSave)
    }

    @Test
    fun `what the server had stands in the form`() {
        val stored = exam("ex", "2026-11-02").copy(side = ImagingSide.entries.first(), bodyPart = "Knie", documents = listOf(document("d1"), document("d2", visible = false)))
        val draft = ImagingExamDraft(stored)
        assertEquals("Knie", draft.bodyPart)
        assertEquals("a file this person may not see stays linked", listOf("d1", "d2"), draft.documentIds)
        assertTrue(draft.patch(`for` = stored)!!.isEmpty)
        assertEquals(listOf("d2"), draft.unlink("d1").patch(`for` = stored)!!.documentIds)
    }

    @Test
    fun `a file is linked once and never more than the server takes`() {
        var draft = ImagingExamDraft(null).link("a").link("a")
        assertEquals(listOf("a"), draft.documentIds)
        repeat(ImagingTextLimit.documents + 5) { draft = draft.link("d$it") }
        assertEquals(ImagingTextLimit.documents, draft.documentIds.size)
        assertEquals("abc", ImagingExamDraft.capped("abcdef", at = 3))
    }

    // MARK: - The list

    @Test
    fun `one group a year in the order they came, those without a day last`() {
        val unread = ImagingExam(id = "x", modality = ImagingModality.Ct, performedAt = "not a day")
        val groups = ImagingPresentation.yearGroups(listOf(exam("a", "2026-11-02"), exam("b", "2025-12-31"), unread, exam("c", "2025-01-01"), exam("d", "2019-06-15")))
        assertEquals(listOf("2026", "2025", "2019", ImagingYearGroup.undated), groups.map { it.year })
        assertEquals(listOf(listOf("a"), listOf("b", "c"), listOf("d"), listOf("x")), groups.map { group -> group.exams.map { it.id } })
        assertEquals(listOf("2025", localized("imaging.examsHeading")), listOf(groups[1].title, groups[3].title))
        assertTrue(ImagingPresentation.yearGroups(emptyList()).isEmpty())
    }

    @Test
    fun `only the files a person may see are counted`() {
        val exam = exam("ex", "2026-11-02").copy(documents = listOf(document("d1"), document("d2", visible = false)))
        assertEquals(1, ImagingPresentation.visibleDocuments(exam).size)
        assertEquals(localized("imaging.fileCount %lld", 1), ImagingPresentation.fileCount(exam))
        assertNull(ImagingPresentation.fileCount(exam("ex", "2026-11-02")))
    }

    private fun document(id: String, visible: Boolean = true): ImagingExamDocument =
        hlJson.decodeFromString("""{"id":"$id","label":${if (visible) "\"Befund\"" else "null"},"date":null,"redacted":${!visible}}""")

    @Test
    fun `pictures stand before the other files`() {
        fun file(id: String, kind: String): InboundDocument = hlJson.decodeFromString(
            """{"id":"$id","kind":"$kind","filename":"$id.pdf","mimeType":"application/pdf","byteSize":3,"status":"STORED","createdAt":"2026-11-02T10:00:00.000Z","updatedAt":"2026-11-02T10:00:00.000Z"}""",
        )
        val files = listOf(file("a", "LAB_RESULT"), file("b", "IMAGING"), file("c", "OTHER"), file("d", "IMAGING"))
        assertEquals(listOf("b", "d", "a", "c"), ImagingDocumentPickerScreen.ordered(files).map { it.id })
        assertEquals(listOf("a", "b", "c", "d"), ImagingDocumentPickerScreen.ordered(files, DocumentKind.labResult).map { it.id })
    }

    // MARK: - Files of a sheet

    @Test
    fun `only a file this sheet made is left behind`() {
        val uploads = listOf("new-1" to true, "old" to false, "new-2" to true, "new-1" to false)
            .fold(ImagingSheetUploads()) { all, (id, isNew) -> all.note(DocumentStoredFile(id = id, isNew = isNew)) }
        assertEquals(listOf("new-1", "new-2"), uploads.leftBehind(keeping = emptyList()))
        assertEquals(listOf("new-2"), uploads.leftBehind(keeping = listOf("new-1", "old")))
        assertTrue(ImagingSheetUploads().note(DocumentStoredFile(id = "old", isNew = false)).isEmpty)
    }

    @Test
    fun `a refused file says why`() {
        Locale.setDefault(Locale.US)
        val large = uploadSentence(DocumentOperationError.Upload(DocumentUploadError.FileTooLarge(20L * 1024 * 1024)))
        assertTrue(large, "20 MB" in large)
        assertEquals(localized("documents.error.unsupportedType"), uploadSentence(DocumentOperationError.Upload(DocumentUploadError.UnsupportedType)))
        assertEquals(localized("documents.error.generic"), uploadSentence(HLError.Offline))
    }
}
