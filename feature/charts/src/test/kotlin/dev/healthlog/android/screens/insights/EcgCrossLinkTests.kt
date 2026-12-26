package dev.healthlog.android.screens.insights

import dev.healthlog.android.models.EcgRecordingDTO
import dev.healthlog.android.screens.ScreensTest
import dev.healthlog.android.util.hlJson
import dev.healthlog.android.util.localized
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The line under "ECG" on the page of the pulse. */
class EcgCrossLinkTests : ScreensTest() {
    private fun recording(day: String, verdict: String?) = hlJson.decodeFromString<EcgRecordingDTO>(
        """{"id":"$day","recordedAt":"${day}T07:00:00Z","sampleCount":0,"hasWaveform":false,"classification":${verdict?.let { "\"$it\"" }}}""",
    )

    @Test
    fun `the count and the newest result are two sentences`() {
        val line = ecgCrossLinkSubtitle(listOf(recording("2026-11-12", "INCONCLUSIVE"), recording("2026-11-28", "NOT_DETECTED")))
        assertTrue(line, line.startsWith(localized("insights.ecg.crossLink.recordingsMany %lld", 2) + " "))
        assertTrue(line, ".," !in line)
        assertEquals("the newest says it, not the first in the list", ecgCrossLinkSubtitle(listOf(recording("2026-11-28", "NOT_DETECTED"), recording("2026-11-12", "INCONCLUSIVE"))), line)
    }

    @Test
    fun `a newest recording without a result adds nothing`() {
        assertEquals(localized("insights.ecg.crossLink.recordingsMany %lld", 2), ecgCrossLinkSubtitle(listOf(recording("2026-11-28", null), recording("2026-11-12", "NOT_DETECTED"))))
        assertEquals(localized("insights.ecg.crossLink.recordingsOne"), ecgCrossLinkSubtitle(listOf(recording("2026-11-28", null))))
    }
}
