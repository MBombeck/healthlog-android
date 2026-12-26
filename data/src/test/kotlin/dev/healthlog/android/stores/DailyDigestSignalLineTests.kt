package dev.healthlog.android.stores

import dev.healthlog.android.models.DailyDigest
import dev.healthlog.android.models.InsightsHealthStatusDTO
import dev.healthlog.android.util.decodeJSON
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** From `DailyDigestSignalLineTests.swift`: the sentence and the quiet line under it are the server's. */
class DailyDigestSignalLineTests {
    private fun decode(json: String): DailyDigest = decodeJSON(json.encodeToByteArray())

    @Test
    fun `the line of the server is shown word for word`() {
        assertEquals("the lead already speaks of it", DELTA, signal(""","signalLine":{"headline":null,"delta":"$DELTA"}""").signalText)
        assertEquals("$HEADLINE, $DELTA", signal(""","signalLine":{"headline":"$HEADLINE","delta":"$DELTA"}""").signalText)
        val none = signal(""","signalLine":null""")
        assertTrue(none.deliversSignalLine && none.topSignal != null)
        assertNull("a null is no line, not one to build", none.signalText)
        val older = signal("")
        assertFalse(older.deliversSignalLine)
        assertEquals("$HEADLINE, $DELTA", older.signalText)
        val broken = signal(""","signalLine":{"headline":7,"delta":["x"]}""")
        assertTrue(broken.deliversSignalLine)
        assertNull(broken.signalText)
        assertEquals(81.0, broken.score?.value)
    }

    @Test
    fun `the lead of the server goes first, then the briefing`() {
        assertEquals("Pulse is settling", signal(""","lead":{"text":"Pulse is settling","source":"signal"}""").lead)
        assertEquals(LEAD, signal(""","lead":null""").lead)
        assertEquals(LEAD, signal("").lead)
    }

    @Test
    fun `without a briefing neither its line nor its lead is shown`() {
        val off = ""","ai":{"briefing":{"available":false,"reason":"operator_disabled","onDeviceAllowed":false}}"""
        assertNull(signal(""","signalLine":{"headline":"$HEADLINE","delta":null}$off""").signalText)
        assertEquals("Blood pressure is in range.", signal(""","lead":{"text":"A sentence.","source":"briefing"}$off""").lead)
    }

    @Test
    fun `what came later never costs the page`() {
        val day = decode(
            """{"generatedAt":"x","phase":"final","sleepPending":false,"score":{"value":81,"band":"green","delta":null,"steadyWeeks":5,"steadyAtLeast":true},"topSignal":null,"briefingLead":null,
            "today":[{"kind":"sleep","label":"Sleep","value":"7 h 20 min","href":"/sleep"},{"kind":"weather_mood","label":"New","value":"later","href":"/x"},"no object"],"restMode":{"day":2},"line":"","worthALook":[]}""",
        )
        assertEquals(5 to true, day.score?.let { it.steadyWeeks to it.steadyAtLeast })
        assertEquals(listOf("sleep", "weather_mood"), day.today.map { it.kind })
        assertEquals(DailyDigest.RestMode(day = 2), day.restMode)
        val broken = decode(
            """{"generatedAt":"","phase":"final","sleepPending":false,"score":{"value":60,"band":"yellow","delta":null,"steadyWeeks":"five"},"topSignal":null,"briefingLead":null,"line":"x","worthALook":[],"restMode":{"day":"two"},"today":7}""",
        )
        assertEquals(60.0, broken.score?.value)
        assertNull(broken.score?.steadyWeeks)
        assertNull(broken.restMode)
        assertTrue(broken.today.isEmpty())
    }

    /** Minimum widths make a band of one's own uneven. It is shown as it came. */
    @Test
    fun `a personal band keeps its edges`() {
        val band = decodeJSON<InsightsHealthStatusDTO.Deviation>("""{"type":"RESTING_HEART_RATE","value":71,"center":58,"low":55,"high":63,"direction":"above"}""".encodeToByteArray())
        assertEquals(Triple(55.0, 58.0, 63.0), Triple(band.low, band.center, band.high))
    }

    private fun signal(more: String) = decode(
        """{"generatedAt":"x","phase":"final","sleepPending":false,"score":{"value":81,"band":"green","delta":null},
        "topSignal":{"sourceMetric":"BLOOD_PRESSURE","tone":"good","headline":"$HEADLINE","nudge":"x","delta":"$DELTA"},"briefingLead":"$LEAD","line":"Blood pressure is in range."$more,"worthALook":[]}""",
    )

    private companion object {
        const val HEADLINE = "Your latest blood pressure is sitting in the optimal band."
        const val DELTA = "↓ ~10 mmHg systolic vs the start of the window"
        const val LEAD = "Your most recent blood pressure sits comfortably in the optimal band."
    }
}
