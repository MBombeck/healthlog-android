package dev.healthlog.android.repositories

import dev.healthlog.android.models.InjectionSite
import dev.healthlog.android.screens.glp1.GLP1LocalRepository
import dev.healthlog.android.screens.glp1.GLP1LocalStore
import dev.healthlog.android.screens.glp1.InjectionSiteRotation
import dev.healthlog.android.screens.glp1.SideEffectEntrySnapshot
import dev.healthlog.android.screens.glp1.SideEffectKind
import dev.healthlog.android.util.HLClock
import java.time.Instant
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The four journals of a GLP-1 medication on the phone. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class GLP1LocalRepositoryTests {
    private val repo = GLP1LocalRepository(GLP1LocalStore(file = null, cipher = null))
    private val id = "med-1"
    private val early: Instant = Instant.ofEpochSecond(1_700_000_000)
    private val late: Instant = Instant.ofEpochSecond(1_800_000_000)
    private val now: Instant
        get() = HLClock.now()

    private fun test(body: suspend CoroutineScope.() -> Unit) = runBlocking(block = body)

    // MARK: - Titration

    @Test
    fun `a step is kept, changed and deleted`() = test {
        val second = repo.addTitrationStep(id, effectiveFrom = late, doseMg = 7.5, note = null)
        val first = repo.addTitrationStep(id, effectiveFrom = early, doseMg = 5.0, note = "Step up")
        assertEquals("the oldest first", listOf(first, second), repo.titrationSteps(id))
        repo.updateTitrationStep(first.id, effectiveFrom = late.plusSeconds(60), doseMg = 10.0, note = "moved up")
        val moved = repo.titrationSteps(id).last()
        assertEquals(listOf(first.id, 10.0, "moved up", late.plusSeconds(60)), listOf(moved.id, moved.doseMg, moved.note, moved.effectiveFrom))
        repo.deleteTitrationStep(second.id)
        assertEquals(listOf(first.id), repo.titrationSteps(id).map { it.id })
    }

    @Test
    fun `what is entered stays within its limits`() = test {
        suspend fun add(dose: Double, note: String? = null) = repo.addTitrationStep(id, effectiveFrom = early, doseMg = dose, note = note)
        assertEquals(GLP1LocalRepository.maxDoseMg, add(5000.0).doseMg, 0.0)
        assertEquals(0.0, add(-1.0).doseMg, 0.0)
        assertNull(add(5.0, note = "   ").note)
        assertEquals(GLP1LocalRepository.maxNoteLength, add(5.0, note = "a".repeat(1000)).note?.length)
    }

    // MARK: - Side-effects

    @Test
    fun `a side effect is kept, found within its window and deleted`() = test {
        val old = repo.addSideEffect(id, loggedAt = now.minusSeconds(100L * 86_400), entry = SideEffectKind.nausea.rawValue, severity = 9, note = "after dinner")
        val recent = repo.addSideEffect(id, loggedAt = now.minusSeconds(5L * 86_400), entry = SideEffectKind.lowEnergy.rawValue, severity = 1, note = null)
        assertEquals(5, old.severity)
        assertEquals(listOf(recent), repo.sideEffects(id, sinceDays = 30))
        assertEquals("the newest first", listOf(recent, old), repo.sideEffects(id, sinceDays = 365))
        repo.deleteSideEffect(old.id)
        assertEquals(listOf(recent), repo.sideEffects(id, sinceDays = 365))
    }

    @Test
    fun `a word of a later version is no kind`() {
        val entry = SideEffectEntrySnapshot(id = "x", medicationID = id, loggedAt = early, kindRaw = "future_kind_xyz", severity = 1, createdAt = early)
        assertNull(entry.kind)
    }

    // MARK: - Pen inventory

    @Test
    fun `a pen is kept, begun, used up and deleted`() = test {
        val closed = repo.addPen(id, manufacturer = "Lilly", doseStrength = "5 mg / dose", dispensedAt = early, firstUsedAt = null, notes = "Pharmacy")
        val begun = repo.addPen(id, manufacturer = "Novo", doseStrength = "1 mg", dispensedAt = late, firstUsedAt = late, notes = null)
        assertEquals("the newest first", listOf(begun, closed), repo.pens(id))
        assertFalse(closed.isActive || closed.isFinished)
        assertTrue(begun.isActive)
        repo.markPenFinished(begun.id, finishedAt = late.plusSeconds(60))
        val finished = repo.pens(id).first()
        assertTrue(finished.isFinished && !finished.isActive)
        assertEquals(late.plusSeconds(60), finished.finishedAt)
        repo.deletePen(begun.id)
        assertEquals(listOf(closed), repo.pens(id))
    }

    // MARK: - Injection sites

    @Test
    fun `a place is kept, listed up to a limit and deleted`() = test {
        val all = (0L until 5L).map { repo.addSite(id, injectedAt = early.plusSeconds(it * 100), site = InjectionSite.abdomenLeftUpper, note = null) }
        assertEquals("the newest first", all.reversed().take(3), repo.sites(id, limit = 3))
        assertEquals(InjectionSite.abdomenLeftUpper, repo.sites(id).first().site)
        all.forEach { repo.deleteSite(it.id) }
        assertTrue(repo.sites(id).isEmpty())
    }

    @Test
    fun `how the server writes a place`() {
        val places = mapOf(
            "abdomen_left_upper" to InjectionSite.abdomenLeftUpper, "  THIGH_LEFT  " to InjectionSite.thighLeft, null to null, "" to null,
            "not_a_site" to null, "__unknown__" to null, "__UNKNOWN__" to null,
        )
        for ((text, site) in places) assertEquals("$text", site, InjectionSite.parse(text))
    }

    // MARK: - Cascade + scoping

    private suspend fun fill(medication: String) {
        repo.addTitrationStep(medication, effectiveFrom = now, doseMg = 5.0, note = null)
        repo.addSideEffect(medication, loggedAt = now, entry = SideEffectKind.nausea.rawValue, severity = 1, note = null)
        repo.addPen(medication, manufacturer = "X", doseStrength = "1 mg", dispensedAt = now, firstUsedAt = null, notes = null)
        repo.addSite(medication, injectedAt = now, site = InjectionSite.armLeft, note = null)
    }

    private suspend fun counts(medication: String) =
        listOf(repo.titrationSteps(medication).size, repo.sideEffects(medication).size, repo.pens(medication).size, repo.sites(medication).size)

    @Test
    fun `each medication has its own, and they go together`() = test {
        fill(id)
        fill("other")
        assertEquals(listOf(1, 1, 1, 1), counts(id))
        repo.deleteAllForMedication(id)
        assertEquals(listOf(0, 0, 0, 0), counts(id))
        assertEquals(listOf(1, 1, 1, 1), counts("other"))
        repo.deleteAll()
        assertEquals(listOf(0, 0, 0, 0), counts("other"))
    }

    // MARK: - The next place

    @Test
    fun `the next place is never the last one`() {
        assertNull(InjectionSiteRotation.suggestNext(recent = emptyList()))
        assertNotEquals(InjectionSite.abdomenLeftUpper, InjectionSiteRotation.suggestNext(recent = listOf(InjectionSite.abdomenLeftUpper)))
        assertNotEquals(InjectionSite.abdomenLeftUpper, InjectionSiteRotation.suggestNext(recent = List(4) { InjectionSite.abdomenLeftUpper }))
        val all = InjectionSite.serverCases
        assertNotNull(InjectionSiteRotation.suggestNext(recent = all))
        assertNotEquals(all.first(), InjectionSiteRotation.suggestNext(recent = all))
        assertNotEquals(InjectionSite.thighLeft, InjectionSiteRotation.suggestNext(recent = List(10) { InjectionSite.thighLeft }, window = 4))
    }
}
