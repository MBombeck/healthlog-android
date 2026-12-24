package dev.healthlog.android.screens.illness

import dev.healthlog.android.models.SymptomDefinition
import dev.healthlog.android.models.SymptomDefinitionList
import dev.healthlog.android.screens.HealthRecordTest
import dev.healthlog.android.util.HLError
import dev.healthlog.android.util.hlJson
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** `SymptomQuickEntryTests.swift`: the entry from the front page. The link of a document to its archive comes with the documents. */
class SymptomQuickEntryTests : HealthRecordTest() {
    private fun definition(id: String, label: String?, isActive: Boolean = true) = SymptomDefinition(id = id, label = label, isActive = isActive)

    @Test
    fun `the limit is that of the server, and eight for an old one`() {
        val limits = mapOf(
            """{"definitions":[],"limit":30}""" to 30, """{"definitions":[]}""" to 8, """{"definitions":[],"limit":null}""" to 8,
            """{"definitions":[],"limit":"30"}""" to 8, """{"definitions":[],"limit":0}""" to 8,
        )
        for ((json, limit) in limits) assertEquals(json, limit, hlJson.decodeFromString(SymptomDefinitionList.serializer(), json).limit)
    }

    @Test
    fun `the filter stands from thirteen symptoms on`() {
        assertFalse(SymptomChipPicker.showsFilter(count = 12))
        assertTrue(SymptomChipPicker.showsFilter(count = 13))
        assertTrue(SymptomChipPicker.showsFilter(count = 30))
    }

    @Test
    fun `the filter takes any case and keeps what is picked`() {
        val list = listOf(definition("1", "Kopfschmerz"), definition("2", "Übelkeit"), definition("3", "Schwindel"), definition("4", null))
        fun shown(filter: String, picked: List<String> = emptyList()) = SymptomChipPicker.filtered(list, filter = filter, picked = picked).map { it.id }
        assertEquals(listOf("1", "2", "3", "4"), shown("  "))
        assertEquals(listOf("1"), shown("kopf"))
        assertEquals(listOf("2", "3"), shown("übel", picked = listOf("3")))
        assertEquals(emptyList<String>(), shown("zzz"))
    }

    @Test
    fun `a hidden symptom is not offered, and none at all says so`() {
        val active = definition("1", "A")
        val hidden = definition("2", "B", isActive = false)
        assertEquals(SymptomQuickEntryState.Ready(listOf(active), episodes = emptyList()), SymptomQuickEntryState.loaded(listOf(active, hidden), episodes = emptyList()))
        assertEquals(SymptomQuickEntryState.NoSymptoms, SymptomQuickEntryState.loaded(listOf(hidden), episodes = emptyList()))
    }

    @Test
    fun `the entry is offered with the journal on and a server that knows the link`() {
        for (version in listOf("1.48.4", "1.43.4")) assertTrue(version, SymptomQuickEntryState.isOffered(illnessEnabled = true, serverVersion = version))
        for (version in listOf("1.43.3", null)) assertFalse("$version", SymptomQuickEntryState.isOffered(illnessEnabled = true, serverVersion = version))
        assertFalse(SymptomQuickEntryState.isOffered(illnessEnabled = false, serverVersion = "1.48.4"))
    }

    @Test
    fun `off is off, a failure can be tried again, and leaving changes nothing`() {
        assertEquals(SymptomQuickEntryState.Disabled("off"), SymptomQuickEntryState.after(HLError.Server(403, "illness.disabled", ""), offReason = "off"))
        assertEquals(SymptomQuickEntryState.Failed, SymptomQuickEntryState.after(HLError.Server(500, null, ""), offReason = null))
        assertNull(SymptomQuickEntryState.after(HLError.Canceled, offReason = null))
    }

    @Test
    fun `without an episode that opened it the page offers those of the store`() =
        assertEquals(emptyList<Any>(), SymptomEventSheet.episodeSource(opening = null, episodes = emptyList()))
}
