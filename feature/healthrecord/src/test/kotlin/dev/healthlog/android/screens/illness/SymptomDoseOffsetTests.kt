package dev.healthlog.android.screens.illness

import dev.healthlog.android.designsystem.HLTimeFormat
import dev.healthlog.android.models.DayDoseOffset
import dev.healthlog.android.models.ServerFeatureKey
import dev.healthlog.android.models.ServerFeatureKeys
import dev.healthlog.android.models.SymptomDefinition
import dev.healthlog.android.models.SymptomEvent
import dev.healthlog.android.models.SymptomEventPage
import dev.healthlog.android.screens.HealthRecordTest
import dev.healthlog.android.util.InMemoryUserDefaults
import dev.healthlog.android.util.hlJson
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** `SymptomDoseOffsetTests.swift`: how long before or after a dose a symptom came. The server says it, the app only words it. */
class SymptomDoseOffsetTests : HealthRecordTest() {
    private val offset = DayDoseOffset(intakeId = "in-1", title = "Metformin", minutes = 130)

    private fun row(offset: DayDoseOffset? = null) = EpisodeSymptomsModel.Row(event(offset), label = "Husten")

    private fun event(offset: DayDoseOffset?) = SymptomEvent(
        id = "s-1", definitionId = "def-cough", occurredAt = "2026-10-02T10:10:00Z", intensity = 4, note = null, episodeId = "ep-a", doseOffset = offset,
    )

    @Test
    fun `a broken offset costs the offset and never the symptom`() {
        fun json(id: String, extra: String = "") =
            """{"id":"$id","definitionId":"d","occurredAt":"2026-10-02T10:10:00Z","intensity":4,"note":null,"episodeId":"ep"$extra}"""
        val events = listOf(
            json("s-1", ""","doseOffset":{"intakeId":"in-1","title":"Metformin","minutes":130}"""), json("s-2"),
            json("s-3", ""","doseOffset":{"title":"broken"}"""), json("s-4", ""","doseOffset":{"intakeId":"in-2","title":"Metformin","minutes":-40}"""),
        )
        val page = hlJson.decodeFromString(SymptomEventPage.serializer(), """{"events":[${events.joinToString(",")}],"limit":500,"hasMore":false}""")
        assertEquals(listOf("s-1" to 130, "s-2" to null, "s-3" to null, "s-4" to -40), page.events.map { it.id to it.doseOffset?.minutes })
        assertEquals(offset, page.events.first().doseOffset)
    }

    @Test
    fun `an older server says nothing about doses`() {
        val json = """{"id":"s-1","definitionId":"d","occurredAt":"2026-10-02T10:10:00Z","intensity":4,"note":null,"episodeId":null}"""
        assertNull(hlJson.decodeFromString(SymptomEvent.serializer(), json).doseOffset)
    }

    @Test
    fun `the offset stands there only when the server names the feature`() {
        val open = "day.dose-offset\nmedication.dose-state"
        assertEquals(offset, EpisodeSymptomsModel.doseOffset(row(offset), featureKeys = open))
        for (keys in listOf(null, "", "medication.dose-state")) assertNull("$keys", EpisodeSymptomsModel.doseOffset(row(offset), featureKeys = keys))
        assertNull(EpisodeSymptomsModel.doseOffset(row(), featureKeys = open))
    }

    @Test
    fun `of the features only the known ones are kept, until the server changes`() {
        val defaults = InMemoryUserDefaults()
        fun isOpen() = ServerFeatureKeys.isOpen(ServerFeatureKey.dayDoseOffset, defaults)
        assertFalse(isOpen())
        ServerFeatureKeys.record(listOf("day.dose-offset", "x.unknown"), defaults)
        assertTrue(isOpen())
        assertEquals("day.dose-offset", defaults.string(forKey = ServerFeatureKeys.defaultsKey))
        ServerFeatureKeys.record(emptyList(), defaults)
        assertFalse(isOpen())
        ServerFeatureKeys.record(listOf("day.dose-offset"), defaults)
        ServerFeatureKeys.forget(defaults)
        assertFalse(isOpen())
    }

    @Test
    fun `the offset comes with the list and not from the day`() = onMain {
        val model = EpisodeSymptomsModel()
        model.load(events = { listOf(event(offset)) }, definitions = { listOf(SymptomDefinition("def-cough", "Husten")) })
        assertEquals(offset, (model.state as EpisodeSymptomsModel.State.Loaded).rows.first().event.doseOffset)
    }

    @Test
    fun `after, before and with the dose`() {
        fun text(minutes: Int) = DoseOffsetFormat.text(offset.copy(minutes = minutes), Locale.US)
        val after = text(130)
        val before = text(-40)
        val withDose = text(0)
        assertTrue(after, "Metformin" in after && HLTimeFormat.duration(130 * 60.0, Locale.US) in after)
        assertTrue(before, HLTimeFormat.duration(40 * 60.0, Locale.US) in before && "-" !in before)
        assertNotEquals(after, before)
        assertTrue(withDose, "Metformin" in withDose)
        for (text in listOf(after, before, withDose)) assertFalse(text, "symptoms.doseOffset" in text)
    }

    @Test
    fun `it is spoken after the symptom`() {
        val spoken = SymptomEventFormat.spokenLabel(row(), doseOffset = offset)
        assertTrue(spoken, spoken.startsWith(SymptomEventFormat.spokenLabel(row())) && "Metformin" in spoken)
    }
}
