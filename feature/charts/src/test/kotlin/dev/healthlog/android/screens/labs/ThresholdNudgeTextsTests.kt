package dev.healthlog.android.screens.labs

import dev.healthlog.android.models.labs.LabRangeStatus
import dev.healthlog.android.models.labs.LabResultDTO
import dev.healthlog.android.screens.ScreensTest
import dev.healthlog.android.services.thresholdnudge.ThresholdNudgeContent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The words of the notice about a reading out of its range: a fact and no advice. */
class ThresholdNudgeTextsTests : ScreensTest() {
    private fun lab(value: Double, low: Double?, high: Double?, status: LabRangeStatus) = LabResultDTO(
        id = "l", biomarkerId = "bm-1", panel = null, analyte = "Glukose", value = value, unit = "mg/dl", referenceLow = low, referenceHigh = high,
        takenAt = "2026-06-21T08:00:00Z", source = "MANUAL", hasNote = false, rangeStatus = status, createdAt = "", updatedAt = "",
    )

    @Test
    fun `it states the reading and the range, and judges nothing`() {
        val content = ThresholdNudgeContent(lab(250.0, 70.0, 180.0, LabRangeStatus.above))
        assertEquals("Ein Wert liegt außerhalb deines Bereichs", content.title)
        assertEquals(
            "Dein Glukose-Wert von 250 mg/dl liegt über dem von dir festgelegten Bereich (70 bis 180).\nInformativer Hinweis, kein medizinischer Rat.",
            content.body.replace('\u00A0', ' ').replace('\u202F', ' '),
        )
        assertEquals("healthlog://labs", content.deepLink)
        val words = (content.title + content.body).lowercase()
        for (word in listOf("alles in ordnung", "gesund", "kein grund zur sorge", "normal", "diagnos", "notfall", "gefahr")) assertFalse(word, word in words)
    }

    @Test
    fun `a bound that is missing is not made up, and a small one is not rounded away`() {
        assertEquals("70 bis 180", ThresholdNudgeContent.formatRange(70.0, 180.0))
        assertEquals("", ThresholdNudgeContent.formatRange(null, null))
        assertEquals("≥ 5", ThresholdNudgeContent.formatRange(5.0, null))
        assertEquals("≤ 0,014", ThresholdNudgeContent.formatRange(null, 0.014))
        assertTrue("0,014" in ThresholdNudgeContent(lab(0.02, null, 0.014, LabRangeStatus.above)).body)
    }
}
