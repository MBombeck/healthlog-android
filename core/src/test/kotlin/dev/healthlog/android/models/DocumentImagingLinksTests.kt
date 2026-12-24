package dev.healthlog.android.models

import dev.healthlog.android.models.documents.DocumentImagingLink
import dev.healthlog.android.models.documents.InboundDocumentDetail
import dev.healthlog.android.models.imaging.ImagingExam
import dev.healthlog.android.models.imaging.ImagingModality
import dev.healthlog.android.models.imaging.ImagingSide
import dev.healthlog.android.util.hlJson
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** The imaging exams a document is filed with, as server 1.51 names them. */
class DocumentImagingLinksTests {
    private fun links(tail: String): List<DocumentImagingLink>? = hlJson.decodeFromString(
        InboundDocumentDetail.serializer(),
        """{"id":"d1","kind":"IMAGING","title":"MRT Knie","filename":"mrt.pdf","mimeType":"application/pdf","byteSize":10,"status":"STORED",""" +
            """"conditionLinks":[],"servingClass":"inline","createdAt":"2026-02-01T09:00:00.000Z","updatedAt":"2026-02-01T09:00:00.000Z","facts":[]$tail}""",
    ).imagingLinks

    @Test
    fun `an older server and a share without labs name none`() {
        assertNull(links(""))
        assertNull(links(""","imagingLinks":null"""))
    }

    @Test
    fun `they keep the order of the server, and a broken row goes alone`() {
        val links = links(
            ""","imagingLinks":[
              {"examId":"e1","modality":"X_RAY","bodyPart":"Knie","side":"LEFT","performedAt":"2024-05-02T00:00:00.000Z"},
              {"modality":"CT","performedAt":"2025-01-01T00:00:00.000Z"},
              {"examId":"e2","modality":"MRI","bodyPart":"  ","side":null,"performedAt":"2026-01-10T00:00:00.000Z"}]""",
        ).orEmpty()
        assertEquals(listOf("e1", "e2"), links.map { it.examId })
        assertEquals(ImagingModality.XRay, links[0].modality)
        assertEquals(ImagingSide.left, links[0].side)
        assertEquals("Knie", links[0].bodyPart)
        assertNull("a blank body part is none", links[1].bodyPart)
        assertNull(links[1].side)
    }

    @Test
    fun `a word this app does not know reads neutrally`() {
        val link = links(
            ""","imagingLinks":[{"examId":"e9","modality":"PET_CT","bodyPart":"Thorax","side":"MIDDLE","performedAt":"2026-01-10T00:00:00.000Z"}]""",
        ).orEmpty().single()
        assertEquals(ImagingModality.Unrecognized("PET_CT"), link.modality)
        assertNull(link.side)
        assertEquals("${ImagingModality.Other.label}, Thorax", link.title)
    }

    @Test
    fun `the title is the one of the exam`() {
        val day = "2026-01-10T00:00:00.000Z"
        val link = DocumentImagingLink(examId = "e1", modality = ImagingModality.Mri, bodyPart = "Knie", side = ImagingSide.right, performedAt = day)
        val exam = ImagingExam(id = "e1", modality = ImagingModality.Mri, performedAt = day, side = ImagingSide.right, bodyPart = "Knie")
        assertEquals(exam.title, link.title)
        assertEquals(ImagingModality.Ct.label, DocumentImagingLink(examId = "e2", modality = ImagingModality.Ct, performedAt = day).title)
    }
}
