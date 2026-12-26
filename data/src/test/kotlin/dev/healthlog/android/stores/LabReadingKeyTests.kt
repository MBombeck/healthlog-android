package dev.healthlog.android.stores

import dev.healthlog.android.models.labs.LabRangeStatus
import dev.healthlog.android.models.labs.LabResultDTO
import dev.healthlog.android.util.Calendar
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LabReadingKeyTests {
    private fun key(name: String, marker: String? = null, day: String = "2026-10-21") = LabReadingKey(markerId = marker, name = name, day = day)

    private fun stored(takenAt: String) = LabResultDTO(
        id = "l1", biomarkerId = "bm", panel = null, analyte = "CRP", value = 3.0, unit = "mg/L", referenceLow = null, referenceHigh = null,
        takenAt = takenAt, source = "OCR", hasNote = false, rangeStatus = LabRangeStatus.unknown, createdAt = takenAt, updatedAt = takenAt,
    )

    @Test
    fun `markers decide where both sides have one, the name where one has none`() {
        assertTrue(key("CRP hs", marker = "bm-crp").isSameReading(key("CRP", marker = "bm-crp")))
        assertFalse(key("Glucose", marker = "bm-blood").isSameReading(key("Glucose", marker = "bm-urine")))
        assertTrue(key("Hämoglobin").isSameReading(key("hamoglobin", marker = "bm-hb")))
        assertFalse(key("Hb").isSameReading(key("Hb", day = "2026-10-22")))
        assertFalse(key("").isSameReading(key("")))
    }

    @Test
    fun `a stored day keeps its date in every zone, an instant is read in the person's`() {
        for ((takenAt, zone) in listOf(
            "2026-10-21T12:00:00.000Z" to "Pacific/Auckland", "2026-10-21T00:00:00Z" to "America/Los_Angeles",
            "2026-10-20T22:30:00Z" to "Europe/Berlin", "2026-10-21" to "America/Los_Angeles",
        )) assertEquals("2026-10-21", LabReadingKey.of(stored(takenAt), calendar = Calendar(ZoneId.of(zone)))?.day)
    }
}
