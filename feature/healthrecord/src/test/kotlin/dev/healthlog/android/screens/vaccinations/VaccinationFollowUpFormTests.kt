package dev.healthlog.android.screens.vaccinations

import dev.healthlog.android.models.Vaccination
import dev.healthlog.android.models.VaccineAntigen
import dev.healthlog.android.models.imaging.ImagingExamDocument
import dev.healthlog.android.models.VaccinationPatch
import dev.healthlog.android.screens.HealthRecordTest
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The form's half of `VaccinationFollowUpTests.swift`; the store's half stands in :data. */
class VaccinationFollowUpFormTests : HealthRecordTest() {
    private val dose = Vaccination(id = "flu", occurredAt = "2026-10-14", antigenSlug = "influenza")

    @Test
    fun `the interval reads as years where it is whole years`() {
        val words = listOf(120, 12, 6, 18).map { VaccinationsPresentation.interval(it, Locale.GERMANY) }
        assertEquals(listOf("10 Jahre", "1 Jahr", "6 Monate", "18 Monate"), words)
    }

    @Test
    fun `the links go out only when known and changed`() {
        val linked = VaccinationDraft.of(dose).link("doc9")
        fun sent(draft: VaccinationDraft, known: List<String>?): VaccinationPatch = checkNotNull(draft.patch(`for` = dose, expiryKey = null, documents = known))
        assertNull("unknown links are left alone", sent(linked, null).documentIds)
        assertTrue(sent(linked, listOf("doc9")).isEmpty)
        assertEquals(listOf("doc9"), sent(linked, listOf("doc1")).documentIds)
        assertEquals(emptyList<String>(), sent(linked.unlink("doc9"), listOf("doc1")).documentIds)
        assertEquals(listOf("a"), linked.unlink("doc9").link("a").link("a").createBody(expiryKey = null)?.documentIds)
        assertNull(VaccinationDraft.of(dose).createBody(expiryKey = null)?.documentIds)
    }

    @Test
    fun `every disease of the catalogue has a name`() {
        assertEquals(VaccineAntigen.slugs.size, VaccineCatalog.antigensByName().size)
        assertEquals(28, VaccineAntigen.slugs.size)
    }

    @Test
    fun `no documents show no row`() = assertTrue(VaccinationsPresentation.files(emptyList<ImagingExamDocument>()).isEmpty() && VaccinationsPresentation.files(null).isEmpty())
}
