package dev.healthlog.android.stores

import dev.healthlog.android.models.DayNotableWindow
import dev.healthlog.android.models.EncounterDTO
import dev.healthlog.android.models.EncounterPreparation
import dev.healthlog.android.models.UpcomingEncounters
import dev.healthlog.android.stores.NextVisitModel.NextVisit
import dev.healthlog.android.stores.NextVisitModel.Phase
import dev.healthlog.android.util.HLError
import java.time.Instant
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Which visit is shown, when there is nothing to show, and what was noticed since the last one. */
class NextVisitModelTests {
    private val plain = NotableWording(
        change = { "${it.kind}:${it.title}" },
        observation = { if (it.kind == "firstValue") null else "${it.kind}:${it.type.orEmpty()}" },
    )
    private val preparation = EncounterPreparation(
        from = "2026-08-12", to = "2026-11-18", basis = EncounterPreparation.Basis.Practitioner,
        since = EncounterPreparation.Since(occurredAt = null, kind = "ROUTINE", practitionerName = "Dr. A", specialty = null),
    )

    private fun visit(id: String, preparation: EncounterPreparation? = this.preparation, status: String = "PLANNED") = EncounterDTO(
        id = id, occurredAt = Instant.ofEpochSecond(1_795_000_000), status = status,
        practitioner = EncounterDTO.Practitioner(name = "Dr. A", specialty = "Dermatology", practice = null), preparation = preparation,
    )

    private fun window(from: String = "2026-08-12", anchor: String = "nextVisit") = DayNotableWindow(
        from = from, to = "2026-11-05", anchor = anchor,
        observations = listOf(
            DayNotableWindow.Observation(date = "2026-09-03", kind = "extremeHigh", type = "WEIGHT", since = "2026-01-02"),
            DayNotableWindow.Observation(date = "2026-08-15", kind = "firstValue", type = "PULSE"),
        ),
        changes = listOf(
            DayNotableWindow.Change(date = "2026-10-01", kind = "doseChange", id = "m1", title = "Lisinopril"),
            DayNotableWindow.Change(date = "2026-08-20", kind = "illnessOnset", id = "e1", title = "Cold"),
        ),
    )

    private fun model(upcoming: List<EncounterDTO>, notable: suspend () -> DayNotableWindow = { window() }) =
        NextVisitModel(fetchUpcoming = { UpcomingEncounters(upcoming) }, fetchNotable = notable, wording = plain)

    private fun loaded(model: NextVisitModel): NextVisit = (model.phase as Phase.Loaded).visit

    @Test
    fun `nothing is booked`() = runBlocking {
        val model = model(emptyList())
        assertTrue(model.load(focus = null))
        assertEquals(Phase.Hidden, model.phase)
    }

    @Test
    fun `the soonest, with what was noticed, the oldest first`() = runBlocking {
        val model = model(listOf(visit("a"), visit("b")))
        model.load(focus = null)
        val next = loaded(model)
        assertEquals("a", next.visit.id)
        assertEquals(listOf("illnessOnset:Cold", "extremeHigh:WEIGHT", "doseChange:Lisinopril"), next.notable.map { it.text })
        assertEquals(listOf("2026-08-20", "2026-09-03", "2026-10-01"), next.notable.map { it.date })
    }

    @Test
    fun `five at most`() {
        val changes = (1..8).map { DayNotableWindow.Change(date = "2026-09-0$it", kind = "labResult", id = "l$it", title = "Lab") }
        val window = DayNotableWindow(from = "2026-08-12", to = "2026-11-05", anchor = "nextVisit", observations = emptyList(), changes = changes)
        val rows = NextVisitModel.rows(window, preparation = preparation, wording = plain)
        assertEquals(NextVisitModel.maxNotableRows, rows.size)
        assertEquals("2026-09-01", rows.first().date)
    }

    @Test
    fun `another window than that of the visit lists nothing, another anchor does not matter`() = runBlocking {
        val other = model(listOf(visit("a"))) { window(from = "2026-10-01", anchor = "lastVisit") }
        other.load(focus = null)
        assertEquals(NextVisit(visit("a"), notable = emptyList()), loaded(other))
        val unknown = model(listOf(visit("a"))) { window(anchor = "future") }
        unknown.load(focus = null)
        assertEquals(3, loaded(unknown).notable.size)
    }

    @Test
    fun `an older server names no window, and nothing is asked for`() = runBlocking {
        val model = model(listOf(visit("a", preparation = null))) { error("nobody may ask") }
        model.load(focus = null)
        assertEquals(NextVisit(visit("a", preparation = null), notable = emptyList()), loaded(model))
    }

    @Test
    fun `the visit stands when the rest fails`() = runBlocking {
        for (failure in listOf(HLError.Server(500, null, "x"), HLError.Server(403, null, "x"), HLError.Offline)) {
            val model = model(listOf(visit("a"))) { throw failure }
            model.load(focus = null)
            assertEquals(NextVisit(visit("a"), notable = emptyList()), loaded(model))
        }
    }

    @Test
    fun `a notification names another one`() = runBlocking {
        val model = model(listOf(visit("a"), visit("b")))
        model.load(focus = "b")
        assertEquals(NextVisit(visit("b"), notable = emptyList()), loaded(model))
        model.load(focus = "gone")
        assertEquals("a", loaded(model).visit.id)
        assertEquals("y", NextVisitModel.visit(toShow = listOf(visit("x", status = "CANCELLED"), visit("y")), focus = "x")?.id)
    }

    @Test
    fun `what a failure means`() {
        val held = Phase.Loaded(NextVisit(visit("a"), notable = emptyList()))
        fun after(error: Throwable, holding: Phase = Phase.Loading) = NextVisitModel.phase(after = error, holding = holding)
        assertEquals(Phase.Disabled("off"), after(HLError.ModuleDisabled("off")))
        assertEquals(Phase.Disabled(null), after(HLError.Server(403, null, "")))
        assertEquals(Phase.Hidden, after(HLError.Server(404, null, "")))
        assertEquals(Phase.Hidden, after(HLError.Offline))
        assertEquals(held, after(HLError.Offline, holding = held))
        assertEquals(Phase.Failed, after(HLError.Server(500, null, "")))
        assertEquals(held, after(HLError.Server(500, null, ""), holding = held))
        assertNull(after(HLError.Canceled, holding = held))
    }

    @Test
    fun `the page offers to try again`() = runBlocking {
        val model = NextVisitModel(fetchUpcoming = { throw HLError.Server(502, null, "") }, fetchNotable = { window() }, wording = plain)
        model.load(focus = null)
        assertEquals(Phase.Failed, model.phase)
    }
}
