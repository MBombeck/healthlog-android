package dev.healthlog.android.screens.timeline

import dev.healthlog.android.models.TimelineItemKind
import dev.healthlog.android.models.TimelineLane
import dev.healthlog.android.models.TimelineLaneKey
import dev.healthlog.android.models.TimelineSymptomOption
import dev.healthlog.android.screens.RuleTest
import dev.healthlog.android.util.hlJson
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The lane of the seizures, and the symptoms that are out of use. */
class TimelineSeizuresAndHiddenSymptomsTests : RuleTest() {
    @Test
    fun `the lane of the seizures stands after the illnesses with an item for each day`() {
        val lane = hlJson.decodeFromString<TimelineLane>(
            """{"key":"seizures","items":[
              {"id":"seizure-day:2026-10-02","kind":"seizureDay","start":"2026-10-02","end":null,"open":false,"label":"Focal, Absence","sub":"3","href":"/seizures"},
              {"id":"seizure-day:2026-10-09","kind":"seizureDay","start":"2026-10-09","end":null,"open":false,"label":"","sub":"1","href":"/seizures"}]}""",
        )
        assertEquals(listOf(TimelineItemKind.seizureDay, TimelineItemKind.seizureDay), lane.items.map { it.kind })
        assertEquals("3", lane.items.first().sub)
        val order = TimelineLaneTrack.order
        assertEquals(order.indexOf(TimelineLaneKey.illness) + 1, order.indexOf(TimelineLaneKey.seizures))
    }

    @Test
    fun `a day of seizures reads its types and its count, without a type the count alone`() {
        val typed = TimelineWording.seizureDayWords(label = "Focal, Absence", sub = "3")
        assertTrue("Focal, Absence" in typed && "3" in typed)
        assertTrue("1" in TimelineWording.seizureDayWords(label = "", sub = "1"))
        assertTrue(TimelineWording.seizureDayWords(label = "", sub = null).isNotEmpty())
    }

    @Test
    fun `a hidden symptom is marked and comes after the current ones`() {
        val current = TimelineSymptomOption(key = "symptom:a", definitionId = "a", label = "Headache", isActive = true)
        val hidden = TimelineSymptomOption(key = "symptom:b", definitionId = "b", label = "Dizziness", isActive = false)
        assertEquals("Headache", TimelineChoicesMenu.symptomTitle(current))
        val marked = TimelineChoicesMenu.symptomTitle(hidden)
        assertTrue(marked != "Dizziness" && "Dizziness" in marked)
        assertEquals(listOf("symptom:a", "symptom:b"), TimelineChoicesMenu.symptomOptions(listOf(hidden, current)).map { it.key })
    }
}
