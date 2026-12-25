package dev.healthlog.android.screens.dashboard

import dev.healthlog.android.models.DailyPriorityItem
import dev.healthlog.android.screens.RuleTest
import dev.healthlog.android.screens.dashboard.HomeDFixtures.replacing
import dev.healthlog.android.screens.dashboard.TodayMorningPresentation.ToDoEntry
import dev.healthlog.android.util.localized
import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The block of the morning: the sentence with its ring, the cards, and "To do today" with its rows and what they do. */
class MorningBlockLayoutTests : RuleTest() {
    private val entries = TodayMorningPresentation.toDoEntries(HomeDFixtures.digestOf(HomeDFixtures.fullDigestJSON))
    private val medications = entries.first { it is ToDoEntry.Fact && it.row.isMedications }
    private fun hint(kind: String) = entries.first { it is ToDoEntry.Hint && it.item.kind == kind }

    @Test
    fun `the ring beside the sentence, above it at large text, and the sentence alone without a score`() {
        assertEquals(TodayHeroReadLayout.columnBesideRing, TodayMorningPresentation.leadLayout(hasScore = true, stacked = false))
        assertEquals(TodayHeroReadLayout.columnAboveRing, TodayMorningPresentation.leadLayout(hasScore = true, stacked = true))
        assertEquals(TodayHeroReadLayout.columnFullWidth, TodayMorningPresentation.leadLayout(hasScore = false, stacked = false))
    }

    @Test
    fun `the medications and the cycle as text, then every hint of the digest as delivered`() {
        assertEquals(
            listOf(TodayMorningPresentation.ToDoRow("Medications", "3 of 5 taken", isMedications = true), TodayMorningPresentation.ToDoRow("Cycle", "Day 12")),
            entries.filterIsInstance<ToDoEntry.Fact>().map { it.row },
        )
        assertEquals(HomeDFixtures.digestOf(HomeDFixtures.fullDigestJSON).rail, entries.filterIsInstance<ToDoEntry.Hint>().map { it.item })
    }

    @Test
    fun `three rows stand, the rest unfolds`() {
        assertEquals(5, entries.size)
        assertTrue(TodayMorningPresentation.toDoFolds(entries))
        assertEquals(entries.take(3), TodayMorningPresentation.shownToDoEntries(entries, expanded = false))
        assertEquals(entries, TodayMorningPresentation.shownToDoEntries(entries, expanded = true))
        val short = TodayMorningPresentation.toDoEntries(HomeDFixtures.digestOf(HomeDFixtures.shortDigestJSON))
        assertEquals(3, short.size)
        assertFalse(TodayMorningPresentation.toDoFolds(short))
    }

    @Test
    fun `titles nobody can read fall back to the names of the app`() {
        val morning = HomeDFixtures.morning(
            """{"lead":{"rank":10,"key":"nothing","text":"Nothing yet.","language":"en"},
             "cards":[{"kind":"night","titleKey":"daily.morningCard.title.night","title":"","ring":null,"lines":[{"text":"Not here yet","href":null}],"sourceValues":[],"href":"/insights/sleep"},
                {"kind":"today_different","titleKey":7,"title":["no"],"ring":null,"lines":[{"text":"Pulse: 92 today","href":null}],"sourceValues":[],"href":"/insights"}],
             "toDo":"Heute zu tun","generatedAt":"x"}""",
        )
        assertEquals(listOf(localized("Last night"), localized("daily.morning.differentToday")), morning.cards.map { TodayMorningPresentation.title(it) })
        assertEquals(localized("daily.morning.toDo"), TodayMorningPresentation.toDoTitle(morning))
    }

    @Test
    fun `the page reads the digest for the asks and for a hero that is away`() {
        assertTrue(TodayHomeDReads.readsDigest(isOn = true, topCardVisible = false))
        assertTrue(TodayHomeDReads.readsDigest(isOn = false, topCardVisible = true))
        assertFalse(TodayHomeDReads.readsDigest(isOn = false, topCardVisible = false))
    }

    // MARK: - What a row does, from `TodayToDoActionTests`

    @Test
    fun `the medications take the next dose, and a tap opens the doses of today`() {
        assertEquals(TodayToDoMain.TakeNextDose, TodayMorningPresentation.main(medications, canTakeDose = true))
        assertNull(TodayMorningPresentation.main(medications, canTakeDose = false))
        assertEquals(TodayToDoTap.ShowIntakes, TodayMorningPresentation.tap(medications))
        assertEquals(localized("Taken"), TodayToDoMain.TakeNextDose.title)
        assertTrue(TodayToDoMain.TakeNextDose.keepsRow)
        assertEquals(TodayToDoMain.TakeNextDose, TodayMorningPresentation.main(hint("dose_window"), canTakeDose = true))
        val tap = TodayMorningPresentation.tap(hint("dose_window")) as TodayToDoTap.Perform
        assertEquals(TodayHeroActionRoute.Intakes, TodayHeroActionRoute.resolve(tap.action.intent, tap.action.href))
    }

    @Test
    fun `a check-up opens its page, by a tap and by a pull`() {
        val row = TodayMorningPresentation.toDoEntries(
            HomeDFixtures.digestOf(
                HomeDFixtures.shortDigestJSON.replacing(
                    """"status": "info", "actions": []""",
                    """"status": "info", "actions": [{ "labelKey": "daily.action.viewCheckups", "intent": "checkup.view", "href": "/checkups" }]""",
                ),
            ),
        ).last { it is ToDoEntry.Hint }
        val main = TodayMorningPresentation.main(row, canTakeDose = true) as TodayToDoMain.Perform
        assertEquals("checkup.view", main.action.intent)
        assertEquals(TodayToDoTap.Perform(main.action), TodayMorningPresentation.tap(row))
        assertEquals(TodayToDoSnooze.Span.untilTomorrow, TodayToDoSnooze.span(row))
    }

    @Test
    fun `a hint with nothing to do is put away, and the check-in keeps its two answers`() {
        assertEquals(TodayToDoMain.Hide("milestone:30d"), TodayMorningPresentation.main(hint("milestone"), canTakeDose = true))
        assertNull(TodayMorningPresentation.tap(hint("milestone")))
        assertNull(TodayMorningPresentation.main(hint("coach_checkin"), canTakeDose = true))
        assertEquals(
            listOf(TodayHeroActionRoute.CoachKeep("plan_1"), TodayHeroActionRoute.CoachLetGo("plan_1")),
            TodayMorningPresentation.answers(hint("coach_checkin")).map { TodayHeroActionRoute.resolve(it.intent, it.href) },
        )
        assertTrue(TodayMorningPresentation.answers(hint("milestone")).isEmpty())
    }

    @Test
    fun `later holds a dose for an hour and everything else until the next day begins`() {
        assertEquals(TodayToDoSnooze.Span.hour, TodayToDoSnooze.span(medications))
        assertEquals(TodayToDoSnooze.Span.hour, TodayToDoSnooze.span(hint("dose_window")))
        assertEquals(TodayToDoSnooze.Span.untilTomorrow, TodayToDoSnooze.span(hint("milestone")))
        assertEquals(now.plusSeconds(3600), TodayToDoSnooze.until(TodayToDoSnooze.Span.hour, now))
        assertEquals(Instant.parse("2026-11-30T23:00:00Z"), TodayToDoSnooze.until(TodayToDoSnooze.Span.untilTomorrow, now))
        val key = medications.baseID
        assertEquals(entries - medications, TodayToDoSnooze.visible(entries, mapOf(key to now.plusSeconds(60)), now))
        assertEquals(entries, TodayToDoSnooze.visible(entries, mapOf(key to now.minusSeconds(1)), now))
    }

    // MARK: - The hint, from `DigestActionKeysTests` and `A4AppointmentActionTests`

    @Test
    fun `one action makes the row a button, two are buttons, none is a line to read`() {
        val action = DailyPriorityItem.Action("daily.action.logDose", "dose.log", "/medications")
        assertEquals(PriorityRailCardAffordance.None, PriorityRailCardAffordance.resolve(emptyList()))
        assertEquals(PriorityRailCardAffordance.WholeCard(action), PriorityRailCardAffordance.resolve(listOf(action)))
        assertEquals(PriorityRailCardAffordance.Buttons(listOf(action, action)), PriorityRailCardAffordance.resolve(listOf(action, action)))
        assertEquals(TodayHeroActionRoute.Visit("v-9"), TodayHeroActionRoute.resolve("checkup.view", "/checkups?visit=v-9"))
        assertEquals(TodayHeroActionRoute.CheckupFrontDoor, TodayHeroActionRoute.resolve("checkup.view", "/checkups"))
    }
}
