package dev.healthlog.android.screens.notifications

import dev.healthlog.android.models.DayNotableWindow
import dev.healthlog.android.models.EncounterPreparation
import dev.healthlog.android.models.TreatmentSeriesStatus
import dev.healthlog.android.designsystem.HLBadge
import dev.healthlog.android.models.UpcomingEncounters
import dev.healthlog.android.testing.AppWords
import dev.healthlog.android.util.hlJson
import dev.healthlog.android.util.localized
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The next visit and what was notable before it, as the server sends them, and the words of the card. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class NextVisitContractTests {
    @get:Rule
    val words = AppWords()

    private val since = """{"id":"enc_0","occurredAt":"2026-08-12T08:00:00.000Z","kind":"ROUTINE","practitionerName":"Dr. A","specialty":"Dermatology"}"""
    private fun visit(id: String = "enc_1", preparation: String? = null) =
        """{"id":"$id","occurredAt":"2026-11-18T09:30:00.000Z","status":"PLANNED","kind":"SPECIALIST","practitioner":{"id":"p1","name":"Dr. A","specialty":"Dermatology","practice":"Practice A"}
        ${preparation?.let { ""","preparation":$it""" }.orEmpty()}}"""

    private fun decode(vararg rows: String) = hlJson.decodeFromString<UpcomingEncounters>("""{"upcoming":[${rows.joinToString(",")}],"past":[]}""").upcoming
    private fun preparation(basis: String, since: String = this.since, tail: String = ""): EncounterPreparation =
        checkNotNull(decode(visit(preparation = """{"from":"2026-08-12","to":"2026-11-18","basis":"$basis","since":$since$tail}""")).single().preparation)

    @Test
    fun `a server without the preparation costs the window, a broken row only itself`() {
        assertNull(decode(visit()).single().preparation)
        assertEquals(listOf("a", "b"), decode(visit("a"), """{"occurredAt":"2026-11-18T09:30:00.000Z"}""", visit("b")).map { it.id })
        assertTrue(hlJson.decodeFromString<UpcomingEncounters>("""{"past":[]}""").upcoming.isEmpty())
    }

    @Test
    fun `every basis has a line, with the visit before and without`() {
        for (basis in listOf("practitioner", "specialty", "kind", "default", "somethingNew")) {
            for (before in listOf(since, "null")) assertTrue(basis, NextVisitFormat.sinceLine(preparation(basis, before)).isNotEmpty())
        }
        assertEquals(EncounterPreparation.Basis.Unknown("somethingNew"), preparation("somethingNew").basis)
    }

    @Test
    fun `a capped window says the last two years, anything else keeps its line`() {
        val capped = NextVisitFormat.sinceLine(preparation("practitioner", tail = ""","capped":true"""))
        assertEquals(localized("visit.next.since.capped"), capped)
        assertNotEquals("visit.next.since.capped", capped)
        val open = NextVisitFormat.sinceLine(preparation("practitioner"))
        assertTrue("Dr. A" in open)
        for (tail in listOf(""","capped":false""", ""","capped":"yes"""")) assertEquals(open, NextVisitFormat.sinceLine(preparation("practitioner", tail = tail)))
    }

    @Test
    fun `what was notable is read row by row`() {
        val window = hlJson.decodeFromString<DayNotableWindow>(
            """{"from":"2026-08-12","to":"2026-11-05","anchor":"somewhereElse","observations":[{"date":"2026-09-01","kind":"extremeHigh","type":"WEIGHT","params":{"since":"2026-02-03","value":81.4}},
            {"date":"2026-09-02","kind":"gap","type":"PULSE","params":{"days":14}},{"kind":"broken"}],"changes":[{"date":"2026-08-20","kind":"doseChange","section":"medications","id":"m1","title":"Ramipril","count":1}]}""",
        )
        assertEquals(listOf("2026-02-03" to null, null to 14), window.observations.map { it.since to it.days })
        assertEquals("Ramipril", window.changes.single().title)
    }

    @Test
    fun `an expired series reads like a completed one`() {
        val completed = TreatmentSeriesWording.status(TreatmentSeriesStatus.Completed)
        assertEquals(completed, TreatmentSeriesWording.status(TreatmentSeriesStatus.Expired))
        assertEquals(HLBadge.Tone.neutral, TreatmentSeriesWording.tone(TreatmentSeriesStatus.Expired))
        assertEquals(HLBadge.Tone.info, TreatmentSeriesWording.tone(TreatmentSeriesStatus.Active))
        assertNull(TreatmentSeriesWording.status(TreatmentSeriesStatus.Unknown("PAUSED")))
    }
}
