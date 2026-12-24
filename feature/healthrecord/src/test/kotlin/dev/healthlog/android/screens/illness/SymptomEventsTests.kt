package dev.healthlog.android.screens.illness

import dev.healthlog.android.models.SymptomDefinition
import dev.healthlog.android.models.SymptomEvent
import dev.healthlog.android.screens.HealthRecordTest
import dev.healthlog.android.util.HLError
import dev.healthlog.android.util.localized
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The page of `SymptomEventsTests.swift`: the symptoms on an episode and what is said when they are refused. */
class SymptomEventsTests : HealthRecordTest() {
    private fun event(id: String = "ev-1", definitionId: String = "def-cough") =
        SymptomEvent(id = id, definitionId = definitionId, occurredAt = "2026-10-02T08:00:00Z", intensity = 5, note = null, episodeId = "ep-a")

    @Test
    fun `a refusal is a plain sentence in the language of the app`() {
        assertEquals(localized("symptoms.error.episodeNotOpen"), SymptomEventSheet.message(HLError.Server(422, "symptoms.episode.notOpen", "Episode did not run at that time")))
        assertEquals(localized("symptoms.error.gone"), SymptomEventSheet.message(HLError.Server(404, "symptoms.event.notFound", "refused")))
        val notAllowed = localized("symptoms.error.notAllowed")
        assertEquals(notAllowed, SymptomEventSheet.message(HLError.ModuleDisabled("illness")))
        assertEquals(notAllowed, SymptomEventSheet.message(HLError.Server(403, "sharing.client.access.denied", "Selected record does not admit this request")))
        assertNull(SymptomEventSheet.message(HLError.Canceled))
        assertEquals(HLError.Offline.userFacingDescription, SymptomEventSheet.message(HLError.Offline))
    }

    @Test
    fun `the symptoms need a server that knows the link`() {
        for (old in listOf(null, "1.43.3", "1.40.0")) assertFalse("$old", EpisodeSymptomsSection.isAvailable(old))
        for (new in listOf("1.43.4", "1.47.0")) assertTrue(new, EpisodeSymptomsSection.isAvailable(new))
    }

    @Test
    fun `a hidden symptom keeps its name, and one without a name says so`() = onMain {
        val model = EpisodeSymptomsModel()
        model.load(
            events = { listOf(event("e1"), event("e2", "def-gone")) },
            definitions = { listOf(SymptomDefinition("def-cough", "Husten", isActive = false), SymptomDefinition("def-throat", "Halsschmerzen")) },
        )
        val rows = (model.state as EpisodeSymptomsModel.State.Loaded).rows
        assertEquals(listOf("Husten", null), rows.map { it.label })
        assertEquals("a hidden one cannot be entered", listOf("def-throat"), model.activeDefinitions.map { it.id })
        assertTrue(model.canLog)
        assertEquals(localized("symptoms.unreadableLabel"), SymptomEventFormat.label(rows[1].label))
        val spoken = SymptomEventFormat.spokenLabel(rows[0])
        assertTrue(spoken, "Husten" in spoken && "5" in spoken && "symptoms." !in spoken)
    }

    @Test
    fun `the card is there with symptoms, or while one can be entered`() {
        val row = EpisodeSymptomsModel.Row(event(), label = "Husten")
        assertTrue(EpisodeSymptomsModel.isVisible(listOf(row), episodeIsActive = false, canLog = false))
        assertTrue(EpisodeSymptomsModel.isVisible(emptyList(), episodeIsActive = true, canLog = true))
        assertFalse(EpisodeSymptomsModel.isVisible(emptyList(), episodeIsActive = true, canLog = false))
        assertFalse(EpisodeSymptomsModel.isVisible(emptyList(), episodeIsActive = false, canLog = true))
    }

    private suspend fun stateAfter(failure: HLError, offReason: String? = null): EpisodeSymptomsModel.State =
        EpisodeSymptomsModel().also { it.load(events = { throw failure }, definitions = { emptyList() }, offReason = { offReason }) }.state

    @Test
    fun `off is off with its reason, and everything else can be tried again`() = onMain {
        assertEquals(EpisodeSymptomsModel.State.Disabled("Ausgeschaltet"), stateAfter(HLError.ModuleDisabled("illness"), offReason = "Ausgeschaltet"))
        assertEquals(EpisodeSymptomsModel.State.Disabled(null), stateAfter(HLError.Server(403, "sharing.access.denied", "")))
        for (failure in listOf(HLError.Offline, HLError.Server(500, null, ""), HLError.Decoding("x"))) {
            assertEquals("$failure", EpisodeSymptomsModel.State.Failed, stateAfter(failure))
        }
        val withoutSymptoms = EpisodeSymptomsModel()
        withoutSymptoms.load(events = { emptyList() }, definitions = { throw HLError.Offline })
        assertEquals(EpisodeSymptomsModel.State.Failed, withoutSymptoms.state)
        assertNull("leaving changes nothing", EpisodeSymptomsModel.stateAfter(HLError.Canceled, offReason = null))
    }

    @Test
    fun `trying again shows the symptoms`() = onMain {
        var tries = 0
        val model = EpisodeSymptomsModel()
        model.load(
            events = {
                tries += 1
                if (tries == 1) throw HLError.Offline
                listOf(event())
            },
            definitions = { listOf(SymptomDefinition("def-cough", "Husten")) },
        )
        assertEquals(EpisodeSymptomsModel.State.Failed, model.state)
        model.reload()
        assertEquals(EpisodeSymptomsModel.State.Loaded(listOf(EpisodeSymptomsModel.Row(event(), label = "Husten"))), model.state)
    }
}
