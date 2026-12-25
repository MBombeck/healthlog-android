package dev.healthlog.android.screens.timeline

import dev.healthlog.android.models.TimelineItem
import dev.healthlog.android.models.TimelineItemKind
import dev.healthlog.android.models.UnitPreferences
import dev.healthlog.android.screens.RuleTest
import dev.healthlog.android.util.hlJson
import dev.healthlog.android.util.localized
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

/** A pregnancy and the time after it read as words and not as codes. */
class TimelinePregnancyWordingTests : RuleTest() {
    @Test
    fun `both kinds are worded`() {
        val items = hlJson.decodeFromString<List<TimelineItem>>(
            """[{"id":"pregnancy:1","kind":"pregnancy","start":"2026-01-10","end":"2026-10-01","open":false,"label":"pregnancy"},
             {"id":"postpartum:1","kind":"postpartum","start":"2026-10-02","end":null,"open":true,"label":"postpartum"}]""",
        )
        assertEquals(listOf(TimelineItemKind.pregnancy, TimelineItemKind.postpartum), items.map { it.kind })
        val wording = TimelineWording(read = null, units = UnitPreferences.standard)
        assertEquals(listOf(localized("timeline.item.pregnancy"), localized("timeline.item.postpartum")), items.map { wording.words(it) })
        assertNotEquals("pregnancy", wording.words(items[0]))
    }
}
