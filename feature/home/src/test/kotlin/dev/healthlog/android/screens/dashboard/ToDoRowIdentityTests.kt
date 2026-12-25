package dev.healthlog.android.screens.dashboard

import dev.healthlog.android.models.DailyPriorityItem
import dev.healthlog.android.screens.RuleTest
import dev.healthlog.android.screens.dashboard.TodayMorningPresentation.ToDoEntry
import org.junit.Assert.assertEquals
import org.junit.Test

/** One identity per row of "To do today" and "Worth a look". */
class ToDoRowIdentityTests : RuleTest() {
    private fun item(kind: String = "dose_window", key: String? = null, title: String = "Medication due", href: String? = "/medications") =
        DailyPriorityItem(kind = kind, itemKey = key, title = title, body = null, status = null, actions = listOf(DailyPriorityItem.Action("dose.log", "dose.log", href)), moduleKey = null)

    private fun ids(vararg items: DailyPriorityItem) = TodayMorningPresentation.ids(items.map { ToDoEntry.Hint(it) })

    @Test
    fun `two rows without a key, with one title and one page, are two`() =
        assertEquals(listOf("hint:dose_window:/medications", "hint:dose_window:/medications#2"), ids(item(), item()))

    @Test
    fun `the title is not the identity`() {
        val ids = ids(item(title = "Ramipril due", href = "/medications/a"), item(title = "Ramipril due", href = "/medications/b"))
        assertEquals(2, ids.toSet().size)
        assertEquals(ids.first(), ids(item(title = "Ramipril fällig", href = "/medications/a")).single())
    }

    @Test
    fun `a row keeps its identity when the card unfolds`() {
        val entries = listOf(ToDoEntry.Fact(TodayMorningPresentation.ToDoRow("Medications", "1 of 2 taken"))) + List(3) { ToDoEntry.Hint(item()) }
        val folded = TodayMorningPresentation.identifiedToDoEntries(entries, expanded = false)
        val open = TodayMorningPresentation.identifiedToDoEntries(entries, expanded = true)
        assertEquals(3 to 4, folded.size to open.size)
        assertEquals(folded.map { it.id }, open.take(3).map { it.id })
        assertEquals(4, open.map { it.id }.toSet().size)
    }

    @Test
    fun `a key stays, and twice the same key is still two rows`() {
        val milestone = item(kind = "milestone", key = "milestone:a")
        assertEquals(listOf("key:milestone:a", "key:milestone:a#2"), ids(milestone, milestone))
        assertEquals(3, TodayHeroWorthALookSection.cardIDs(listOf(milestone, item(), milestone)).toSet().size)
    }
}
