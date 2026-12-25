package dev.healthlog.android.screens.medications

import dev.healthlog.android.models.Medication
import dev.healthlog.android.models.MedicationSchedule
import dev.healthlog.android.models.ScheduleEntry
import dev.healthlog.android.screens.glp1.SideEffectEntrySnapshot
import dev.healthlog.android.screens.glp1.SideEffectKind
import dev.healthlog.android.screens.glp1.SideEffectSeverityBridge
import dev.healthlog.android.screens.glp1.SideEffectsLogbookSection
import dev.healthlog.android.testing.AppWords
import dev.healthlog.android.util.HLClock
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Side effects in the words and on the scale of the server. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class SideEffectTaxonomyM10Tests {
    @get:Rule
    val words = AppWords()

    private val serverEntries = listOf(
        "NAUSEA", "VOMITING", "DIARRHEA", "CONSTIPATION", "ABDOMINAL_PAIN", "HYPOGLYCEMIA_SYMPTOMS", "DEHYDRATION", "ANOREXIA", "ELECTROLYTE_FATIGUE",
        "INJECTION_REDNESS", "INJECTION_SWELLING", "INJECTION_BRUISING", "INJECTION_INDURATION", "BRAIN_FOG", "DIZZINESS", "LOW_MOOD", "LOW_ENERGY",
        "EARLY_SATIETY", "GASTROPARESIS_LIKE", "DYSGEUSIA", "GALLBLADDER_DISCOMFORT",
    )

    @Test
    fun `every entry of the server reads as its own kind and goes back unchanged`() {
        assertEquals(serverEntries, serverEntries.map { SideEffectKind.from(serverEntry = it).serverEntry })
        assertEquals(21, serverEntries.map { SideEffectKind.from(serverEntry = it) }.toSet().size)
    }

    @Test
    fun `without the key the picker offers the 21 entries in the order of the web`() {
        assertEquals(serverEntries, SideEffectKind.pickerCases(headacheOffered = false).map { it.serverEntry })
        assertEquals(SideEffectKind.headache, SideEffectKind.fromStoredRaw("HEADACHE"))
    }

    private fun medication(form: String?, drugClass: String?) =
        Medication(id = "m", name = "M", dose = "1", treatmentClass = drugClass, schedule = MedicationSchedule(emptyList<ScheduleEntry>()), deliveryForm = form)

    @Test
    fun `a tablet is not asked about its injection site, only a GLP-1 medication about its own group`() {
        val general = listOf(SideEffectKind.Category.gastrointestinal, SideEffectKind.Category.metabolic, SideEffectKind.Category.cognitive)
        assertEquals(general, SideEffectKind.Category.offered(medication("ORAL", null)))
        assertEquals((general + SideEffectKind.Category.injectionSite).toSet(), SideEffectKind.Category.offered(medication("INJECTION", null)).toSet())
        assertEquals(true, SideEffectKind.Category.glp1Specific in SideEffectKind.Category.offered(medication(null, "GLP1")))
    }

    @Test
    fun `each entry has its own name, and one nobody knows has another`() {
        val picked = SideEffectKind.pickerCases(headacheOffered = true)
        val names = (picked + SideEffectKind.skinReaction + SideEffectKind.other).map(SideEffectsLogbookSection::kindLabel)
        assertEquals(24, names.toSet().size)
        assertTrue(SideEffectsLogbookSection.kindLabel(SideEffectKind.unknown) !in names)
        assertTrue(SideEffectKind.skinReaction !in picked && SideEffectKind.other !in picked)
    }

    @Test
    fun `five steps with five names`() {
        assertEquals(5, (1..5).map(SideEffectsLogbookSection::severityLabel).toSet().size)
        for (step in 1..5) assertNotNull(SideEffectsLogbookSection.severityStatus(step))
        assertEquals("significant", SideEffectSeverityBridge.labelKey(3))
    }

    @Test
    fun `rows of early versions read as what the server got`() {
        assertEquals(SideEffectKind.dizziness, SideEffectKind.fromStoredRaw("headache"))
        assertEquals(SideEffectKind.lowEnergy, SideEffectKind.fromStoredRaw("fatigue"))
        assertEquals(SideEffectKind.anorexia, SideEffectKind.fromStoredRaw("appetite_loss"))
        assertEquals(SideEffectKind.injectionRedness, SideEffectKind.fromStoredRaw("injection_site_reaction"))
        val now = HLClock.now()
        fun row(kind: String, severity: Int) = SideEffectEntrySnapshot(id = "l", medicationID = "m", loggedAt = now, kindRaw = kind, severity = severity, createdAt = now)
        assertEquals("the old scale went from 0 to 3", 3, row("nausea", 2).likertSeverity)
        assertEquals(4, row("NAUSEA", 4).likertSeverity)
    }
}
