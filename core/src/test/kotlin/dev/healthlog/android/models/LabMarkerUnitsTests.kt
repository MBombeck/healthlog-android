package dev.healthlog.android.models

import dev.healthlog.android.models.labs.BiomarkerDTO
import dev.healthlog.android.models.labs.BiomarkerPatch
import dev.healthlog.android.models.labs.BiomarkerUnitFactor
import dev.healthlog.android.models.labs.LabUnit
import dev.healthlog.android.models.labs.LabsRefusal
import dev.healthlog.android.util.HLError
import dev.healthlog.android.util.InMemoryUserDefaults
import dev.healthlog.android.util.KnownServerVersion
import dev.healthlog.android.util.UserDefaults
import dev.healthlog.android.util.hlJson
import dev.healthlog.android.util.localized
import java.util.Locale
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The unit of a marker, the further ones it takes readings in, and what the server refuses about them. */
class LabMarkerUnitsTests {
    private fun marker(json: String): BiomarkerDTO = hlJson.decodeFromString(BiomarkerDTO.serializer(), json)
    private val milli = BiomarkerUnitFactor(unit = "mil/mm3", factor = 1000.0)

    // MARK: - A server without further units

    @Test
    fun `an older server offers none, and nothing about them is sent`() {
        val old = marker("""{"id":"bm","name":"Glucose","unit":"mg/dL","aliases":[]}""")
        assertNull(old.units)
        assertFalse(BiomarkerUnitFactor.editable(on = old))
        assertEquals(emptyList<BiomarkerUnitFactor>(), BiomarkerUnitFactor.offered(`for` = old))
        assertFalse("units" in body(BiomarkerPatch(name = "Glucose")))
    }

    private fun body(patch: BiomarkerPatch) = hlJson.encodeToJsonElement(BiomarkerPatch.serializer(), patch).jsonObject

    // MARK: - Further units

    @Test
    fun `an empty list still means the server takes them`() {
        val some = marker("""{"id":"bm","name":"Leukocytes","unit":"10^3/µL","units":[{"unit":"mil/mm3","factor":1000},{"unit":"/nL","factor":1}]}""")
        assertEquals(listOf(milli, BiomarkerUnitFactor(unit = "/nL", factor = 1.0)), some.units)
        assertTrue(BiomarkerUnitFactor.editable(on = some))
        val none = marker("""{"id":"bm","name":"Glucose","unit":"mg/dL","units":[]}""")
        assertTrue(BiomarkerUnitFactor.editable(on = none))
        assertEquals(emptyList<BiomarkerUnitFactor>(), BiomarkerUnitFactor.offered(`for` = none))
    }

    @Test
    fun `a marker without a unit has nothing for a factor to point into`() {
        for (unit in listOf("", "1")) assertFalse(unit, BiomarkerUnitFactor.editable(on = marker("""{"id":"bm","name":"INR","unit":"$unit","units":[]}""")))
    }

    @Test
    fun `what the editor takes`() {
        assertEquals(1000.0, BiomarkerUnitFactor.parseFactor("1000"))
        for (text in listOf("0", "-2", "2000000000000", "")) assertNull(text, BiomarkerUnitFactor.parseFactor(text))
        assertEquals("mil/mm3", BiomarkerUnitFactor.cleanUnit("  mil/mm3 "))
        assertNull(BiomarkerUnitFactor.cleanUnit("   "))
        assertNotNull(BiomarkerUnitFactor.cleanUnit("x".repeat(32)))
        assertNull(BiomarkerUnitFactor.cleanUnit("x".repeat(33)))
    }

    @Test
    fun `the marker's own unit and a listed one are refused before the server sees them`() {
        fun clash(unit: String) = BiomarkerUnitFactor.clash(unit, markerUnit = "10^3/µL", units = listOf(milli))
        assertEquals(localized("labs.units.sameAsMarker %@", "10³/µl"), clash("10^3/µl"))
        assertEquals(localized("labs.units.duplicate %@", "MIL/mm3"), clash("MIL/mm3"))
        assertNull(clash("/nL"))
        assertEquals(milli, BiomarkerUnitFactor.match(" mil/mm3", `in` = listOf(milli)))
        assertNull(BiomarkerUnitFactor.match("", `in` = listOf(milli)))
    }

    @Test
    fun `the line about a factor`() = assertEquals(
        localized("labs.units.factorLine %@ %@ %@", "mil/mm3", "1,000", "10³/µL"), milli.line(markerUnit = "10^3/µL", locale = Locale.US),
    )

    @Test
    fun `an edit takes out what it removed, changes what it changed, and keeps what others added`() {
        val pico = BiomarkerUnitFactor(unit = "/pL", factor = 1000.0)
        val giga = BiomarkerUnitFactor(unit = "G/L", factor = 1.0)
        assertEquals(listOf(pico), BiomarkerUnitFactor.applying(emptyList(), from = listOf(milli), onto = listOf(milli, pico)))
        val corrected = BiomarkerUnitFactor(unit = "MIL/mm3", factor = 1_000_000.0)
        assertEquals(listOf(corrected, pico), BiomarkerUnitFactor.applying(listOf(corrected), from = listOf(milli), onto = listOf(milli, pico)))
        assertEquals(
            listOf(milli, pico, giga), BiomarkerUnitFactor.applying(listOf(milli), from = listOf(milli), onto = listOf(milli, pico, giga)),
        )
        val many = List(10) { BiomarkerUnitFactor(unit = "u$it", factor = 1.0) }
        assertEquals(BiomarkerUnitFactor.limit, BiomarkerUnitFactor.applying(listOf(giga), from = emptyList(), onto = many).size)
    }

    // MARK: - How a unit is written

    @Test
    fun `a power of ten reads raised and is sent as it was typed`() {
        val shown = mapOf("10^6/µL" to "10⁶/µL", "10^12/L" to "10¹²/L", "x10^-3" to "x10⁻³", "10^3/µL" to "10³/µL")
        for ((raw, text) in shown) {
            assertEquals(text, LabUnit.display(raw))
            assertEquals(text, LabUnit.suffix(raw))
            assertEquals("5 $text", LabUnit.appending(raw, to = "5"))
        }
        assertEquals("mg/dL", LabUnit.display("mg/dL"))
        assertEquals("10^", LabUnit.display(" 10^ "))
        assertEquals("", LabUnit.display("1"))
        assertEquals("", LabUnit.display(null))
        assertNull(LabUnit.suffix("1"))
        assertEquals("10^3/µL", LabUnit.wire(typed = " 10^3/µL ", noUnit = false))
        val sent = body(BiomarkerPatch(units = listOf(BiomarkerUnitFactor(unit = "10^9/L", factor = 1.0))))
        assertEquals(setOf("units"), sent.keys)
        assertEquals("""{"unit":"10^9/L","factor":1.0}""", sent.getValue("units").jsonArray.single().toString())
    }

    // MARK: - The unit of the marker

    private fun server(version: String?): UserDefaults =
        InMemoryUserDefaults(version?.let { mapOf<String, Any>(KnownServerVersion.defaultsKey to it) }.orEmpty())

    @Test
    fun `an empty unit and the unity both mean none`() {
        for (unit in listOf("", "  ", "1")) assertTrue(unit, LabUnit.isNoUnit(unit))
        assertFalse(LabUnit.isNoUnit("mg/dL"))
        assertTrue(LabUnit.sameMarkerUnit("", "1"))
        assertFalse(LabUnit.sameMarkerUnit("", "mg/dL"))
    }

    @Test
    fun `the unit is sent only when it really changes`() {
        fun sent(stored: String, edited: String) = LabUnit.markerPatchUnit(stored = stored, edited = edited)
        for ((stored, edited) in listOf("" to "1", "1" to "1", "mg/dL" to "mg/dL", "mg/dL " to "mg/dL")) assertNull("$stored to $edited", sent(stored, edited))
        for ((stored, edited) in listOf("" to "mg/dL", "1" to "mg/dL", "1" to "dpt", "mg/dL" to "1", "mg/dL" to "mmol/L")) {
            assertEquals("$stored to $edited", edited, sent(stored, edited))
        }
        val renamed = BiomarkerPatch(name = "Urine protein", unit = LabUnit.markerPatchUnit(stored = "", edited = LabUnit.wire(typed = "", noUnit = true)))
        assertEquals(setOf("name"), body(renamed).keys)
    }

    @Test
    fun `an empty unit is held on a server that refuses every change of it`() {
        for ((version, editable) in listOf(null to false, "1.47.6" to false, "1.47.7" to true, "1.48.0" to true, "1.50.0" to true)) {
            assertEquals(version, editable, LabUnit.markerUnitEditable(stored = "", defaults = server(version)))
            for (stored in listOf("mg/dL", "1", null)) assertTrue("$version $stored", LabUnit.markerUnitEditable(stored = stored, defaults = server(version)))
        }
    }

    @Test
    fun `only a real unit is locked by its numbers`() {
        for (unit in listOf("mg/dL", "dB HL")) assertTrue(unit, LabUnit.markerUnitLocks(stored = unit))
        for (unit in listOf("", " ", "1", null)) assertFalse("$unit", LabUnit.markerUnitLocks(stored = unit))
    }

    // MARK: - Refusals

    @Test
    fun `each refusal says what is wrong`() {
        fun said(code: String) = LabsRefusal.sentence(HLError.Server(status = 422, code = code, message = "x"))
        assertEquals(localized("labs.refusal.unitLocked"), said("biomarkers.unit.locked"))
        assertEquals(localized("labs.refusal.unitUnset"), said("labs.unit.unset"))
        assertEquals(localized("labs.units.markerUnitUnset"), said("biomarkers.units.marker_unit_unset"))
        assertEquals(localized("labs.units.duplicate.unnamed"), said("biomarkers.units.duplicate"))
        assertEquals(localized("labs.units.sameAsMarker.unnamed"), said("biomarkers.units.same_as_marker_unit"))
        assertNull(said("something.else"))
        assertTrue(LabsRefusal.isMarkerUnitUnset(HLError.Server(status = 422, code = "labs.unit.unset", message = "x")))
        assertFalse(LabsRefusal.isMarkerUnitUnset(HLError.Server(status = 422, code = "biomarkers.unit.locked", message = "x")))
        assertFalse(LabsRefusal.isMarkerUnitUnset(HLError.RefusedWithReason(code = "labs.unit.mismatch", reason = "unknown_unit")))
    }

    @Test
    fun `the marker that needs a unit is the linked one, else the one the name stands for`() {
        val markers = listOf(
            marker("""{"id":"bm_va","name":"Visus, rechtes Auge","unit":"1"}"""),
            marker("""{"id":"bm_prot","name":"Urine protein","unit":"","aliases":["Eiweiß im Urin"]}"""),
        )
        fun found(linkedId: String?, analyte: String) = LabsRefusal.markerNeedingUnit(linkedId = linkedId, analyte = analyte, `in` = markers)?.id
        assertEquals("bm_va", found("bm_va", ""))
        assertEquals("bm_prot", found(null, " urine PROTEIN "))
        assertEquals("bm_prot", found(null, "Eiweiß im Urin"))
        assertNull(found(null, "Harnstoff"))
        assertNull(found(null, ""))
        assertNull(found("gone", "Urine protein"))
    }
}
