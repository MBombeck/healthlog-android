package dev.healthlog.android.screens.labs

import androidx.compose.runtime.snapshots.Snapshot
import dev.healthlog.android.models.ServerFeatureKey
import dev.healthlog.android.models.ServerFeatureKeys
import dev.healthlog.android.models.VisitSuggestions
import dev.healthlog.android.models.labs.BiomarkerUnitFactor
import dev.healthlog.android.screens.RecordsWorld
import dev.healthlog.android.screens.ScreensTest
import dev.healthlog.android.stores.labsStore
import dev.healthlog.android.util.Task
import dev.healthlog.android.util.localized
import java.math.BigDecimal
import java.math.MathContext
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.robolectric.Shadows.shadowOf

/** A number leaves the form with the unit that stood beside it, so a marker that changed its unit meanwhile does not take it as one in the new. */
class LabStatedUnitTests : ScreensTest() {
    private val world = RecordsWorld()
    private val store get() = world.container.labsStore

    @After
    fun close() {
        ServerFeatureKeys.forget()
        world.close()
    }

    private fun run(work: suspend () -> Unit) {
        var isDone = false
        Task {
            work()
            isDone = true
        }
        val end = System.nanoTime() + 20_000_000_000
        while (!isDone) {
            assertTrue("never done", System.nanoTime() < end)
            Snapshot.sendApplyNotifications()
            shadowOf(android.os.Looper.getMainLooper()).idle()
            Thread.sleep(5)
        }
    }

    private fun sent(method: String): String = synchronized(world.writes) { world.writes.single { it.startsWith("$method labs") } }

    @Test
    fun `a new reading of a marker names the unit of the marker`() {
        run {
            store.load()
            val form = AddLabResultState(store) { VisitSuggestions(emptyList(), null) }
            form.choose("ldl")
            form.draft = form.draft.copy(valueText = "112")
            assertTrue(form.save())
        }
        assertTrue(sent("POST"), "\"unit\":\"mg/dl\"" in sent("POST"))
    }

    /** The server keeps no unit beside a text, so a bound says its own. */
    @Test
    fun `a bound typed by hand carries the printed unit, and a word does not`() {
        for ((typed, printed, kept) in listOf(
            Triple("<5", "mmol/l", "<5 mmol/l"), Triple("≥ 2,5", " mmol/l ", "≥ 2,5 mmol/l"), Triple("<5", "mg/dL", "<5"), Triple("<5", "", "<5"),
            Triple("<5 mmol/l", "mmol/l", "<5 mmol/l"), Triple("<5mmol/l", "mmol/l", "<5mmol/l"), Triple("negativ", "mmol/l", "negativ"),
        )) {
            world.writes.clear()
            run {
                store.load()
                val form = AddLabResultState(store) { VisitSuggestions(emptyList(), null) }
                form.choose("ldl")
                form.draft = form.draft.copy(resultType = LabResultType.qualitative, qualitativeText = typed, printedUnit = printed)
                assertTrue(form.save())
            }
            assertTrue("$typed in $printed: ${sent("POST")}", "\"valueText\":\"$kept\"" in sent("POST") && "\"unit\"" !in sent("POST"))
        }
    }

    /** What a correction of [id] to 5.4 sends. */
    private fun corrected(id: String, unit: String = "", instead: Pair<Int, String>? = null): EditLabResultState {
        lateinit var form: EditLabResultState
        run {
            store.load()
            form = EditLabResultState(store, store.labs.first { it.id == id })
            if (instead != null) {
                world.instead["PUT labs/$id"] = instead
                world.hasUnstatedUnit = true
            }
            form.valueText = "5,4"
            form.statedUnit = unit
            form.save()
        }
        return form
    }

    private fun knows(unitChange: Boolean) = ServerFeatureKeys.record(if (unitChange) listOf(ServerFeatureKey.labMarkerUnitChange.rawValue) else emptyList())

    @Test
    fun `a correction names the unit only to a server that takes it`() {
        knows(unitChange = false)
        corrected("l1")
        assertFalse(sent("PUT"), "\"unit\"" in sent("PUT"))
        world.writes.clear()
        knows(unitChange = true)
        corrected("l1")
        assertTrue(sent("PUT"), "\"unit\":\"mg/dl\"" in sent("PUT"))
    }

    @Test
    fun `a number without a unit gets the one the person names, and none that was guessed`() {
        knows(unitChange = true)
        world.hasUnstatedUnit = true
        corrected("l0")
        assertFalse(sent("PUT"), "\"unit\"" in sent("PUT"))
        world.writes.clear()
        corrected("l0", unit = "mmol/l")
        assertTrue(sent("PUT"), "\"unit\":\"mmol/l\"" in sent("PUT"))
    }

    @Test
    fun `a marker that changed its unit meanwhile is read again, and what was typed stays`() {
        knows(unitChange = true)
        val form = corrected("l1", instead = 409 to """{"data":null,"error":"moved","meta":{"errorCode":"biomarkers.unit.moved"}}""")
        assertEquals(localized("labs.refusal.unitMoved"), form.saveError)
        assertEquals("5,4", form.valueText)
        assertTrue("read again", store.labs.any { it.id == "l0" })
    }

    /** For a while after a marker changed its unit the server takes no bound and no factor that does not say its own. */
    @Test
    fun `the bounds and factors of a marker say what they are in`() {
        for (isOpen in listOf(false, true)) {
            knows(unitChange = isOpen)
            run {
                store.load()
                val marker = store.biomarkers.first { it.unit == "mg/dl" }
                BiomarkerEditorState(store, marker).apply { fields = fields.copy(upperBound = "120") }.save()
                assertEquals(isOpen, "\"numbersUnit\":\"mg/dl\"" in synchronized(world.writes) { world.writes.single { it.startsWith("PUT biomarkers") } })
                world.writes.clear()
                store.setUnits(listOf(BiomarkerUnitFactor(unit = "mmol/l", factor = 38.67)), editedFrom = marker.units.orEmpty(), `for` = marker.id, into = marker.unit)
                assertEquals(isOpen, "\"numbersUnit\":\"mg/dl\"" in synchronized(world.writes) { world.writes.single { it.startsWith("PUT biomarkers") } })
            }
            world.writes.clear()
        }
    }

    /** A bound the server converted has more digits than anybody reads. Saving the name alone sends it back as it was, rounded at the fifteenth. */
    @Test
    fun `a bound nobody touched keeps its digits`() {
        val bounds = listOf(0.012933678758407, 1.0 / 3, 116.00928074245939, 5.17196793, 1234567.89012345)
        val markers = bounds.mapIndexed { index, bound ->
            """{"id":"m$index","name":"M$index","unit":"mmol/l","lowerBound":$bound,"upperBound":${bound * 3},"panel":null,"hasContext":false,"context":null,"createdAt":"","updatedAt":""}"""
        }
        world.instead["GET biomarkers"] = 200 to """{"biomarkers":[${markers.joinToString(",")}]}"""
        run { store.load() }
        for ((index, bound) in bounds.withIndex()) {
            world.writes.clear()
            run { BiomarkerEditorState(store, store.biomarkers.first { it.id == "m$index" }).apply { fields = fields.copy(name = "N$index") }.save() }
            val body = synchronized(world.writes) { world.writes.single { it.startsWith("PUT biomarkers/m$index") } }
            for ((key, stored) in listOf("lowerBound" to bound, "upperBound" to bound * 3)) {
                val sent = Regex("\"$key\":([-0-9.Ee]+)").find(body)?.groupValues?.get(1)?.toDouble()
                assertEquals(body, BigDecimal(stored).round(MathContext(15)).toDouble(), sent)
            }
        }
    }
}
