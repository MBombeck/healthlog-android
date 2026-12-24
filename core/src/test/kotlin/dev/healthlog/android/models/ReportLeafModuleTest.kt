package dev.healthlog.android.models

import dev.healthlog.android.models.imaging.ReportLeafModule
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** From `ImagingExamTests.swift`. */
class ReportLeafModuleTest {
    @Test
    fun `a part of a report goes with its area`() {
        assertFalse(ReportLeafModule.isShown("IMAGING_EXAMS", modules = mapOf("imaging" to false)))
        assertTrue(ReportLeafModule.isShown("IMAGING_EXAMS", modules = emptyMap()))
        assertTrue("nobody has said that it is off", ReportLeafModule.isShown("IMAGING_EXAMS", modules = null))
        assertTrue(ReportLeafModule.isShown("LAB_RESULTS", modules = mapOf("imaging" to false)))
    }
}
