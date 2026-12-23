package dev.healthlog.android.designsystem

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import dev.healthlog.android.medicalsources.MedicalSourceCatalog
import dev.healthlog.android.medicalsources.MedicalSourceID
import dev.healthlog.android.medicalsources.MedicalSourceTopic
import dev.healthlog.android.medicalsources.sources
import dev.healthlog.android.models.MetricKind
import dev.healthlog.android.util.Localized
import dev.healthlog.android.util.localized
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The content behind an (i), the link to the sources, and the words of the recurring controls in the texts that ship. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class HLInfoContentTests {
    private val before = Localized.catalogue
    private val application: Application get() = ApplicationProvider.getApplicationContext()

    @Before
    fun install() {
        Localized.catalogue = ResourceCatalogue { application.resources }
    }

    @After
    fun restore() {
        Localized.catalogue = before
    }

    @Test
    fun `a sources link opens the method and then the references of its topic`() {
        val content = HLInfoContent.sources(MedicalSourceTopic.Correlations)
        assertEquals("sources.sheet.correlations", content.identifier)
        assertEquals(localized("sources.sheet.title"), content.title)
        assertNull(content.about)
        assertEquals(listOf(localized("sources.sheet.methodTitle")), content.sections.map { it.title })
        assertEquals(listOf(localized("sources.method.correlations")), content.sections.single().paragraphs)
        assertEquals(MedicalSourceCatalog.sources(MedicalSourceTopic.Correlations), content.references)
        assertTrue(content.isMedical)
        assertFalse(content.showsHubLink)
        assertTrue(HLInfoContent.sources(MedicalSourceTopic.AiAssistant).showsHubLink)
    }

    @Test
    fun `a topic with a method alone is still medical, a glossary is not`() {
        val content = HLInfoContent.sources(MedicalSourceTopic.Vorsorge)
        assertTrue(content.references.isEmpty())
        assertTrue(content.isMedical)
        assertFalse(content.isEmpty)
        val glossary = HLInfoContent("T", "t", sections = listOf(HLInfoContent.Section("A", listOf("B"))))
        assertFalse(glossary.isMedical)
        assertFalse(glossary.isEmpty)
        assertTrue(HLInfoContent("T", "t").isEmpty)
    }

    @Test
    fun `a method section leads with the words of the screen`() {
        val section = HLInfoContent.Section.method(MedicalSourceTopic.PulsePressureMAP, lead = "Lead.")
        assertEquals(localized("sources.methodTitle.pulsePressureMAP"), section?.title)
        assertEquals(listOf("Lead.", localized("sources.method.pulsePressureMAP")), section?.paragraphs)
        assertNull(HLInfoContent.Section.method(MedicalSourceTopic.Metric(MetricKind.painNRS)))
    }

    @Test
    fun `a reference that two sections cite is listed once`() {
        val content = HLInfoContent(
            "T", "t",
            topic = MedicalSourceTopic.Metric(MetricKind.bloodPressure),
            sections = listOfNotNull(HLInfoContent.Section.method(MedicalSourceTopic.BloodPressureClassification)),
        )
        val ids = content.references.map { it.id }
        assertEquals(ids.distinct(), ids)
        assertTrue(MedicalSourceID.esh2023Hypertension in ids)
    }

    @Test
    fun `a topic without a source and a method has no link`() {
        assertTrue(HLSourcesLink.isRenderable(MedicalSourceTopic.Correlations))
        assertTrue(HLSourcesLink.isRenderable(MedicalSourceTopic.Metric(MetricKind.bloodPressure)))
        assertTrue(HLSourcesLink.isRenderable(MedicalSourceTopic.Vorsorge))
        assertFalse(HLSourcesLink.isRenderable(MedicalSourceTopic.Metric(MetricKind.painNRS)))
        assertFalse(HLSourcesLink.isRenderable(MedicalSourceTopic.Metric(MetricKind.unknown)))
        assertEquals("sources.bpClassification", HLSourcesLink.identifier(MedicalSourceTopic.BloodPressureClassification))
    }

    private fun controlWords() = HLControlWord.entries.associate { it to localized(it.catalogKey) }

    @Test
    @Config(qualifiers = "de")
    fun `the control words in German`() = assertEquals(
        listOf("Abbrechen", "Speichern", "Fertig", "Schließen", "Hinzufügen", "Löschen", "Bearbeiten", "Erneut versuchen"),
        controlWords().values.toList(),
    )

    @Test
    @Config(qualifiers = "en")
    fun `the control words in English`() =
        assertEquals(listOf("Cancel", "Save", "Done", "Close", "Add", "Delete", "Edit", "Try again"), controlWords().values.toList())

    @Test
    @Config(qualifiers = "nl")
    fun `the control words in Dutch`() = assertEquals(
        listOf("Annuleren", "Opslaan", "Gereed", "Sluiten", "Toevoegen", "Verwijderen", "Bewerken", "Opnieuw proberen"),
        controlWords().values.toList(),
    )
}
