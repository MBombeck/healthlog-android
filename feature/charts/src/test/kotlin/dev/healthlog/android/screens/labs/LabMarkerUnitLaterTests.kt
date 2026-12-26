package dev.healthlog.android.screens.labs

import dev.healthlog.android.models.labs.LabUnit
import dev.healthlog.android.models.labs.LabsRefusal
import dev.healthlog.android.screens.ScreensTest
import dev.healthlog.android.util.HLError
import dev.healthlog.android.util.InMemoryUserDefaults
import dev.healthlog.android.util.KnownServerVersion
import dev.healthlog.android.util.localized
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** A marker without a unit takes one later; a reading for it waits until then. */
class LabMarkerUnitLaterTests : ScreensTest() {
    private fun defaults(server: String?) = InMemoryUserDefaults().apply { if (server != null) set(server, forKey = KnownServerVersion.defaultsKey) }

    @Test
    fun `only a real unit shows the lock note`() {
        for (unit in listOf("mg/dL", "dB HL")) assertTrue(unit, LabUnit.markerUnitLocks(unit))
        for (unit in listOf("", " ", "1", null)) assertFalse("$unit", LabUnit.markerUnitLocks(unit))
    }

    @Test
    fun `an empty unit can be changed only from server 1_47_7, other units always`() {
        for ((version, editable) in listOf(null to false, "1.47.6" to false, "1.47.7" to true, "1.48.0" to true, "1.50.0" to true)) {
            val defaults = defaults(version)
            assertEquals("$version", editable, LabUnit.markerUnitEditable("", defaults))
            for (unit in listOf("mg/dL", "1", null)) assertTrue("$unit on $version", LabUnit.markerUnitEditable(unit, defaults))
        }
    }

    @Test
    fun `the unit is sent only when it really changes`() {
        val edits = listOf(
            Triple("", "1", null), Triple("1", "1", null), Triple("mg/dL", "mg/dL", null), Triple("mg/dL ", "mg/dL", null),
            Triple("", "mg/dL", "mg/dL"), Triple("1", "dpt", "dpt"), Triple("mg/dL", "1", "1"), Triple("mg/dL", "mmol/L", "mmol/L"),
        )
        for ((stored, edited, sent) in edits) assertEquals("$stored to $edited", sent, LabUnit.markerPatchUnit(stored, edited))
        assertNull("a rename of a marker without a unit", LabUnit.markerPatchUnit("", LabUnit.wire(typed = "", noUnit = true)))
    }

    @Test
    fun `a locked and a missing unit have sentences of their own`() {
        val locked = HLError.Server(422, "biomarkers.unit.locked", "x")
        val unset = HLError.Server(422, "labs.unit.unset", "x")
        assertEquals(localized("labs.refusal.unitLocked"), LabsRefusal.sentence(locked))
        assertEquals(localized("labs.refusal.unitUnset"), LabsRefusal.sentence(unset))
        assertTrue(LabsRefusal.isMarkerUnitUnset(unset))
        assertFalse(LabsRefusal.isMarkerUnitUnset(locked))
        assertFalse(LabsRefusal.isMarkerUnitUnset(HLError.RefusedWithReason("labs.unit.mismatch", "unknown_unit")))
    }

    @Test
    fun `the refusal points at the linked marker, else at the one the analyte names`() {
        val markers = listOf(labMarker("bm_va", "Visus, rechtes Auge", unit = "1"), labMarker("bm_prot", "Urine protein", aliases = listOf("Eiweiß im Urin")))
        assertEquals("bm_va", LabsRefusal.markerNeedingUnit(linkedId = "bm_va", analyte = "", `in` = markers)?.id)
        assertEquals("bm_prot", LabsRefusal.markerNeedingUnit(linkedId = null, analyte = " urine PROTEIN ", `in` = markers)?.id)
        assertEquals("bm_prot", LabsRefusal.markerNeedingUnit(linkedId = null, analyte = "Eiweiß im Urin", `in` = markers)?.id)
        assertNull(LabsRefusal.markerNeedingUnit(linkedId = null, analyte = "Harnstoff", `in` = markers))
        assertNull(LabsRefusal.markerNeedingUnit(linkedId = null, analyte = "", `in` = markers))
        assertNull(LabsRefusal.markerNeedingUnit(linkedId = "gone", analyte = "Urine protein", `in` = markers))
    }

    @Test
    fun `the page of the marker reads its history again when the unit changes`() {
        assertNotEquals(
            BiomarkerDetailScreen.historyKey(labMarker("bm_1", "Visus", unit = "1"), "Visus"), BiomarkerDetailScreen.historyKey(labMarker("bm_1", "Visus", unit = "dpt"), "Visus"),
        )
        assertEquals("Visus", BiomarkerDetailScreen.historyKey(null, "Visus"))
    }

    @Test
    fun `the eye and the hearing test bring 18 markers, right before left`() {
        val vision = BiomarkerSeedCatalog.seeds(`in` = BiomarkerSeedPanel.vision)
        val hearing = BiomarkerSeedCatalog.seeds(`in` = BiomarkerSeedPanel.hearing)
        assertEquals(listOf("visual-acuity-right", "visual-acuity-left", "sphere-right", "sphere-left", "cylinder-right", "cylinder-left"), vision.map { it.slug })
        assertEquals(12, hearing.size)
        assertEquals("hearing-250-right" to "hearing-8000-left", hearing.first().slug to hearing.last().slug)
        assertTrue(hearing.all { it.unit == "dB HL" && it.lowerBound == null && it.upperBound == 20.0 })
        assertTrue("a number without a unit", LabUnit.isUnity(BiomarkerSeedCatalog.seed("visual-acuity-left")?.unit))
        assertEquals("dpt", BiomarkerSeedCatalog.seed("sphere-right")?.unit)
        assertTrue((vision + hearing).none { it.hasExplainer })
        assertEquals(listOf(BiomarkerSeedPanel.vision, BiomarkerSeedPanel.hearing), BiomarkerSeedPanel.entries.takeLast(2))
    }
}
