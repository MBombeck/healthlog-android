package dev.healthlog.android.stores

import dev.healthlog.android.Answer
import dev.healthlog.android.models.Glp1DoseChangeDTO
import dev.healthlog.android.pharmacokinetics.GLP1DrugCatalog
import dev.healthlog.android.pharmacokinetics.GLP1DrugCatalog.DrugID
import dev.healthlog.android.repositories.Glp1DoseChangeRepository
import dev.healthlog.android.screens.glp1.GLP1LocalRepository
import dev.healthlog.android.screens.glp1.GLP1LocalStore
import dev.healthlog.android.screens.glp1.TitrationLadderEntry.Source
import dev.healthlog.android.screens.glp1.TitrationLadderStore
import dev.healthlog.android.util.HLClock
import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The steps of a dose, those of the server and those of this phone in one line. */
class TitrationLadderStoreTests : StoreTest() {
    private val early: Instant = Instant.ofEpochSecond(1_700_000_000)
    private val late: Instant = Instant.ofEpochSecond(1_800_000_000)

    private fun store(drug: DrugID? = null) = TitrationLadderStore(
        "med-1", catalogDrug = drug?.let { GLP1DrugCatalog.drug(`for` = it) }, repo = GLP1LocalRepository(GLP1LocalStore(file = null, cipher = null)),
    )

    private fun step(id: String, from: Instant, dose: Double) = Glp1DoseChangeDTO(id = id, effectiveFrom = from, doseValue = dose, doseUnit = "mg")

    private fun TitrationLadderStore.line() = mergedTimeline.map { it.doseMg to it.source }

    @Test
    fun `nothing recorded, nothing shown`() = onMain {
        for (store in listOf(store(), store(DrugID.tirzepatide))) {
            store.load(emptyList())
            assertTrue(store.mergedTimeline.isEmpty())
            assertNull(store.currentStep)
            assertTrue(store.catalogTimelineSteps.isEmpty())
        }
    }

    @Test
    fun `those of the server, the oldest first`() = onMain {
        val store = store()
        store.load(listOf(step("srv2", late, 7.5), step("srv1", early, 5.0)))
        assertEquals(listOf(5.0 to Source.server, 7.5 to Source.server), store.line())
        assertEquals(7.5, store.currentStep?.doseMg)
    }

    @Test
    fun `those of the phone beside those of the server`() = onMain {
        val store = store()
        assertNull(store.add(effectiveFrom = early, doseMg = 2.5, note = "first"))
        store.load(emptyList())
        assertEquals(listOf(2.5 to Source.local), store.line())
        store.load(listOf(step("srv1", late, 7.5)))
        assertEquals(listOf(2.5 to Source.local, 7.5 to Source.server), store.line())
    }

    @Test
    fun `of two on one day the one of the phone stands`() = onMain {
        val store = store()
        store.add(effectiveFrom = late, doseMg = 7.5, note = "here")
        store.load(listOf(step("srv1", late, 5.0)))
        assertEquals(listOf(7.5 to Source.local), store.line())
    }

    /** A step the web wrote in units. iOS 1.7 sends every correction in milligrams. */
    @Test
    fun `a corrected step keeps its unit`() = onMain {
        server.answer = { Answer.data("""{"doseChange":{"id":"srv1","effectiveFrom":"2027-01-15T08:00:00.000Z","doseValue":12,"doseUnit":"IE"}}""") }
        val store = TitrationLadderStore("med-1", catalogDrug = null, repo = GLP1LocalRepository(GLP1LocalStore(file = null, cipher = null), Glp1DoseChangeRepository(world.api)))
        store.load(listOf(Glp1DoseChangeDTO(id = "srv1", effectiveFrom = late, doseValue = 10.0, doseUnit = "IE")))
        assertNull(store.update(id = "srv1", effectiveFrom = late, doseMg = 12.0, note = null))
        val sent = server.requests.last { it.method == "PATCH" }.body?.utf8().orEmpty()
        assertTrue(sent, "\"doseUnit\":\"IE\"" in sent)
    }

    @Test
    fun `the schedule of the label ends at the recorded dose`() = onMain {
        val expected = mapOf(
            (DrugID.tirzepatide to 5.0) to listOf(2.5, 5.0),
            (DrugID.tirzepatide to 15.0) to listOf(2.5, 5.0, 7.5, 10.0, 12.5, 15.0),
            (DrugID.semaglutide to 0.5) to listOf(0.25, 0.5),
        )
        for ((given, doses) in expected) {
            val store = store(given.first)
            store.add(effectiveFrom = HLClock.now(), doseMg = given.second, note = null)
            store.load(emptyList())
            assertEquals("$given", doses, store.catalogTimelineSteps.map { it.doseMg })
            assertTrue(store.catalogTimelineSteps.last().isCurrent)
        }
        val unknown = store()
        unknown.add(effectiveFrom = HLClock.now(), doseMg = 1.0, note = null)
        assertTrue(unknown.catalogTimelineSteps.isEmpty())
    }

    @Test
    fun `changed and deleted`() = onMain {
        val store = store()
        store.add(effectiveFrom = early, doseMg = 5.0, note = "initial")
        val id = store.mergedTimeline.single().id
        assertNull(store.update(id = id, effectiveFrom = late, doseMg = 7.5, note = "moved"))
        val moved = store.mergedTimeline.single()
        assertEquals(listOf(7.5, "moved", late), listOf(moved.doseMg, moved.note, moved.effectiveFrom))
        assertTrue(store.delete(id = id))
        assertTrue(store.mergedTimeline.isEmpty())
    }
}
