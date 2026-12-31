package dev.healthlog.android.screens.dashboard

import dev.healthlog.android.models.ComplianceCurrentDose
import dev.healthlog.android.models.DailyPriorityItem
import dev.healthlog.android.screens.RuleTest
import dev.healthlog.android.screens.dashboard.TodayMorningPresentation.ToDoEntry
import dev.healthlog.android.stores.MedicationDigestFilter
import dev.healthlog.android.stores.MedicationTodayCount
import dev.healthlog.android.stores.MedicationTodayState
import dev.healthlog.android.util.localized
import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Swift: the feedback of 28 November on the start page. Every card leads somewhere, and the medications are said by name. */
class HomeFeedbackTests : RuleTest() {
    private val at: Instant get() = now.plusSeconds(3600)

    private fun state(scheduled: Int, taken: Int, open: Int, ids: Set<String> = setOf("m1")) =
        MedicationTodayState.Confirmed(MedicationTodayCount(scheduled, taken, open, ids))

    private fun candidate(name: String, state: String? = null, target: Instant? = null, overdueSince: Instant? = null, nextDueAt: Instant? = null, overdue: Boolean = false) =
        TodayMedicationLine.Candidate(name, target?.let { ComplianceCurrentDose(targetAt = it, state = state, dueAt = it, overdueSince = overdueSince) }, nextDueAt, overdue)

    @Test
    fun `last night leads to the sleep score, today different to the readiness`() {
        val (night, today) = HomeDFixtures.morning(
            """{"lead":{"rank":8,"key":"in_range","text":"x","language":"en"},"cards":[
              {"kind":"night","title":"Last night","ring":{"score":74,"band":"yellow","fresh":true,"asOfDay":"2026-11-28"},"lines":[],"sourceValues":[],"href":"/insights/scores/sleep"},
              {"kind":"today_different","title":"Different today","ring":{"score":81,"band":"green","fresh":true,"asOfDay":"2026-11-28"},"lines":[],"sourceValues":[],"href":"/insights/scores/readiness"}],
              "generatedAt":"2026-11-28T06:00:00.000Z"}""",
        ).cards
        assertEquals(TodayMorningTarget.Score(TodayScoreTile.Score.sleep), TodayMorningPresentation.target(night))
        assertEquals(TodayMorningTarget.Score(TodayScoreTile.Score.readiness), TodayMorningPresentation.target(today))
    }

    @Test
    fun `values out of range open the insights, a linked line the page of its value`() {
        val card = HomeDFixtures.morning(
            """{"lead":{"rank":1,"key":"vital_outside","text":"x","language":"en"},"cards":[{"kind":"today_different","title":"Different today","ring":null,
              "lines":[{"text":"Resting pulse 72","href":"/insights/resting-heart-rate"},{"text":"Respiratory rate 19","href":null}],"sourceValues":[],"href":"/insights"}],
              "generatedAt":"2026-11-28T06:00:00.000Z"}""",
        ).cards.single()
        assertEquals(TodayMorningTarget.Route(TodayHeroActionRoute.InsightsOverview), TodayMorningPresentation.target(card))
        assertEquals(TodayMorningTarget.Route(TodayHeroActionRoute.Insights("resting-heart-rate")), TodayMorningPresentation.target(card.lines[0]))
        assertEquals(TodayMorningTarget.None, TodayMorningPresentation.target(card.lines[1]))
    }

    @Test
    fun `the next dose stands by name and time`() {
        val line = TodayMedicationLine.resolve(listOf(candidate("Ramipril", "upcoming", at)), state(2, 1, 1), now)
        assertEquals(TodayMedicationLine.Due("Ramipril", at, openToday = 1), line)
        assertEquals(localized("daily.morning.toDo.medication.dueAt %@ %@", "Ramipril", "08:00"), line.text { "08:00" })
    }

    @Test
    fun `an overdue dose comes first, with the time it turned overdue`() {
        val since = now.minusSeconds(1800)
        val doses = listOf(candidate("Metformin", "upcoming", now.plusSeconds(600)), candidate("Ramipril", "overdue", since.minusSeconds(3600), overdueSince = since))
        assertEquals(TodayMedicationLine.Overdue("Ramipril", since, openToday = 2), TodayMedicationLine.resolve(doses, state(3, 1, 2, setOf("m1", "m2")), now))
    }

    @Test
    fun `without a resolved dose the slot of the medication says it`() {
        val due = now.minusSeconds(600)
        fun line(overdue: Boolean) = TodayMedicationLine.resolve(listOf(candidate("Ramipril", nextDueAt = due, overdue = overdue)), state(1, 0, 1), now)
        assertEquals(TodayMedicationLine.Overdue("Ramipril", due, openToday = 1), line(overdue = true))
        assertEquals(TodayMedicationLine.Due("Ramipril", due, openToday = 1), line(overdue = false))
    }

    @Test
    fun `all taken is said, nothing planned or nothing confirmed leaves the words of the server`() {
        fun line(state: MedicationTodayState) = TodayMedicationLine.resolve(emptyList(), state, now)
        assertEquals(TodayMedicationLine.AllTaken, line(state(3, 3, 0)))
        assertEquals(localized("daily.morning.toDo.medication.allTaken"), TodayMedicationLine.AllTaken.text())
        for (state in listOf(state(0, 0, 0), MedicationTodayState.Unknown, MedicationTodayState.Unconfirmed(scheduled = 2))) assertEquals(TodayMedicationLine.None, line(state))
        assertNull(TodayMedicationLine.None.text())
    }

    @Test
    fun `with every dose of today taken one that has been due for days is still named`() {
        val due = now.minusSeconds(4 * 86_400)
        val waiting = listOf(candidate("Semaglutide", nextDueAt = due, overdue = true).copy(medicationId = "m2"))
        for (state in listOf(state(3, 3, 0, emptySet()), state(0, 0, 0, emptySet()))) {
            val earlier = MedicationTodayState.Confirmed(state.count.copy(earlierMedicationIds = setOf("m2")))
            assertEquals(TodayMedicationLine.Overdue("Semaglutide", due, openToday = 1), TodayMedicationLine.resolve(waiting, earlier, now))
            assertEquals("m2", TodayMedicationLine.medicationId(waiting, earlier, now))
        }
    }

    @Test
    fun `how many are open is said from two on`() {
        fun text(open: Int) = TodayMedicationLine.Due("Ramipril", at, openToday = open).text { "08:00" }
        val base = localized("daily.morning.toDo.medication.dueAt %@ %@", "Ramipril", "08:00")
        assertEquals(base, text(1))
        assertEquals(localized("daily.morning.toDo.medication.withRest %@ %lld", base, 3), text(3))
    }

    @Test
    fun `the row of the medications carries the line`() {
        val digest = HomeDFixtures.digestOf(
            """{"generatedAt":"2026-11-28T07:00:00.000Z","phase":"final","sleepPending":false,"score":null,"topSignal":null,"briefingLead":null,"line":"",
              "today":[{"kind":"medication","label":"Medications","value":"0 of 5 taken","href":null}],"worthALook":[]}""",
        )
        fun row(entries: List<ToDoEntry>) = (entries.first() as ToDoEntry.Fact).row
        val row = row(TodayMorningPresentation.toDoEntries(digest, medicationLine = TodayMedicationLine.AllTaken))
        assertEquals("Medications" to localized("daily.morning.toDo.medication.allTaken"), row.title to row.detail)
        assertEquals("0 of 5 taken", row(TodayMorningPresentation.toDoEntries(digest)).detail)
    }

    @Test
    fun `the emergency card opens its page, later puts it away for the day`() {
        val ask = HomeDFixtures.asks(
            """[{"kind":"emergency_wallet","tier":"due","itemKey":"emergency_wallet:card-1","title":"Emergency card","body":"Keep it at hand","subject":null,"futureField":{"x":1},
              "actions":[{"labelKey":"daily.action.add","intent":"emergency.wallet.add","href":"/about-me#wallet","extra":true},
                {"labelKey":"daily.action.later","intent":"ask.later:ask-later:2026-11-28:emergency_wallet:card-1"}],"learnMore":null}]""",
        ).single()
        val (add, later) = ask.actions
        assertEquals(TodayAskRoute.EmergencyWallet, TodayAskRoute.resolve(add, ask.kind))
        assertEquals(TodayAskRoute.Later("ask-later:2026-11-28:emergency_wallet:card-1"), TodayAskRoute.resolve(later, ask.kind))
        assertFalse(TodayAskRoute.EmergencyWallet.takesRowAway)
        val other = DailyPriorityItem.Action(labelKey = "daily.action.add", intent = "something.new", href = null)
        assertEquals(TodayAskRoute.EmergencyWallet, TodayAskRoute.resolve(other, "emergency_wallet"))
        assertEquals(TodayAskRoute.None, TodayAskRoute.resolve(other, "sync_issue"))
    }

    /** Swift: two cases of `DoseStateOnOpenTests`. */
    @Test
    fun `a hint about a dose goes once the rows say it is done`() {
        fun hint(id: String?) = DailyPriorityItem(kind = "dose", itemKey = null, title = "x", body = null, status = null, moduleKey = null, actions = listOf(DailyPriorityItem.Action("daily.action.log", "dose.log", "/medications" + id?.let { "?highlight=$it" }.orEmpty())))
        val (general, named) = hint(null) to hint("med-1")
        fun visible(state: MedicationTodayState) = MedicationDigestFilter.visible(listOf(general, named), state)
        assertTrue(visible(MedicationTodayState.Unconfirmed(scheduled = 2)).isEmpty())
        assertTrue(visible(state(2, 2, 0, emptySet())).isEmpty())
        assertEquals("med-1 is done, the general one stays", listOf(general), visible(state(2, 1, 1, setOf("med-2"))))
        assertEquals(2, visible(MedicationTodayState.Unknown).size)
    }

    @Test
    fun `the fact of the medications counts the confirmed rows`() {
        fun fact(state: MedicationTodayState) = MedicationDigestFilter.factValue("1 of 3 taken", state)
        assertEquals(localized("med.compliance.caption.taken", 3, 3), fact(state(3, 3, 0, emptySet())))
        assertEquals(localized("dashboard.compliance.dosesToday %lld", 3), fact(MedicationTodayState.Unconfirmed(scheduled = 3)))
        assertEquals("1 of 3 taken", fact(MedicationTodayState.Unknown))
    }
}
