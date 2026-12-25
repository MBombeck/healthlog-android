package dev.healthlog.android.screens.dashboard

import androidx.compose.ui.unit.dp
import dev.healthlog.android.designsystem.DynamicTypeSize
import dev.healthlog.android.designsystem.HLLayout
import dev.healthlog.android.designsystem.HLPage
import dev.healthlog.android.designsystem.HLPageWidth
import dev.healthlog.android.models.DailyDigest
import dev.healthlog.android.models.DailyPriorityItem
import dev.healthlog.android.models.RhythmEventsDTO
import dev.healthlog.android.screens.RuleTest
import dev.healthlog.android.screens.dashboard.tiles.RhythmEventsTileModel
import dev.healthlog.android.util.localized
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The card of the day on a server without the morning: its facts, its ring and what stands under them. */
class TodayHeroLayoutTests : RuleTest() {
    private fun digest(fields: String) = HomeDFixtures.digestOf("""{"date":"2026-11-13","lead":"A calm day."$fields}""")

    // MARK: - From `TodayHeroCalmLayoutTests`

    @Test
    fun `every mix of score, facts and text size has one layout`() {
        fun layout(score: Boolean, facts: Boolean) = listOf(false, true).map { TodayHeroReadLayout.resolve(score, facts, stacked = it) }
        assertEquals(listOf(TodayHeroReadLayout.none, TodayHeroReadLayout.none), layout(score = false, facts = false))
        assertEquals(listOf(TodayHeroReadLayout.columnFullWidth, TodayHeroReadLayout.columnFullWidth), layout(score = false, facts = true))
        assertEquals(listOf(TodayHeroReadLayout.ringCentred, TodayHeroReadLayout.ringCentred), layout(score = true, facts = false))
        assertEquals(listOf(TodayHeroReadLayout.columnBesideRing, TodayHeroReadLayout.columnAboveRing), layout(score = true, facts = true))
        assertEquals(listOf(false, false, true, true), listOf(DynamicTypeSize.large, DynamicTypeSize.xLarge, DynamicTypeSize.xxLarge, DynamicTypeSize.accessibility5).map(TodayHeroReadLayout::stacks))
    }

    @Test
    fun `without a ring two facts or more stand in two columns`() {
        val full = TodayHeroReadLayout.columnFullWidth
        assertEquals(listOf(2, 2, 1, 1), listOf(2, 5, 1, 0).map { full.factColumns(it, stacked = false) })
        assertEquals(1, full.factColumns(3, stacked = true))
        for (layout in TodayHeroReadLayout.entries - full) assertEquals(1, layout.factColumns(4, stacked = false))
    }

    @Test
    fun `what counts as something beside the ring`() {
        val facts = (1..7).joinToString(",") { """{"kind":"k$it","label":"L$it","value":"V$it","href":null}""" }
        val full = digest(""","today":[$facts]""")
        assertTrue(TodayHeroFacts.hasContent(full) && TodayHeroCard.availableScore(full) == null)
        assertEquals(TodayHeroFacts.maxFacts, TodayHeroFacts.facts(full).size)
        val score = digest(""","score":{"value":74,"band":"green","delta":null,"steadyWeeks":5}""")
        assertFalse(TodayHeroFacts.hasContent(score))
        assertEquals("the steady weeks stand under the ring", listOf(localized("today.hero.steady %lld", 5)), TodayHeroFacts.footnotes(score))
        val rest = digest(""","restMode":{"day":2}""")
        assertTrue("without a ring the rest mode stands on the left", TodayHeroFacts.hasContent(rest))
        assertEquals(listOf(localized("today.restMode.day %lld", 2)), TodayHeroFacts.footnotes(rest))
        val signal = digest(""","signalLine":{"headline":null,"delta":"-2 bpm vs. your 7 and 30 day mean"}""")
        assertFalse("the line of the signal is no fact", TodayHeroFacts.hasContent(signal))
    }

    /** From `TodayHeroQuietCardTests`. */
    @Test
    fun `the sleep shows its length alone, every other fact as delivered`() {
        fun shown(kind: String, value: String) = TodayHeroFacts.displayValue(DailyDigest.TodayFact(kind = kind, label = "x", value = value, href = null, moduleKey = null))
        assertEquals("8 h 34 min", shown("sleep", "8 h 34 min, 1 h 22 min more than usual"))
        assertEquals("7,5 Std.", shown("sleep", "7,5 Std."))
        assertEquals("4 checked, all in range", shown("vitals", "4 checked, all in range"))
    }

    // MARK: - Hints

    private fun action(intent: String) = DailyPriorityItem.Action("daily.action.viewMilestone", intent, null)
    private fun hint(vararg actions: DailyPriorityItem.Action) =
        DailyPriorityItem(kind = "milestone", itemKey = "milestone:steps:2026-11-12", title = "New record", body = null, status = "success", actions = actions.toList(), moduleKey = null)

    @Test
    fun `a hint never carries more than three buttons, and one is said as a hint`() {
        val actions = (1..4).map { action("milestone.view.$it") }
        assertEquals(PriorityRailCardAffordance.Buttons(actions.take(3)), PriorityRailCardAffordance.resolve(hint(*actions.toTypedArray()).boundedActions))
        assertEquals(TodayHeroCopy.actionLabel("daily.action.viewMilestone"), PriorityRailCardAffordance.WholeCard(actions[0]).accessibilityHint)
        assertNull(PriorityRailCardAffordance.None.accessibilityHint)
        assertTrue(hint(actions[0]).isDismissible)
        assertTrue(TodayHeroWorthALookSection.isShown(listOf(hint())) && !TodayHeroWorthALookSection.isShown(emptyList()))
    }

    // MARK: - The page

    @Test
    fun `the tiles follow the grid of the app and thin out with the text`() {
        val columns = mapOf(320 to 1, 440 to 1, 540 to 1, 669 to 2, 744 to 2, 834 to 2, 1032 to 3, 1376 to 3)
        assertEquals(columns, columns.mapValues { TodayLayout.tileColumns(HLPage.contentWidth(it.key.dp, HLPageWidth.surface)) })
        val sizes = mapOf(DynamicTypeSize.large to 3, DynamicTypeSize.accessibility1 to 2, DynamicTypeSize.accessibility3 to 1, DynamicTypeSize.accessibility5 to 1)
        for ((size, maximum) in sizes) assertTrue("$size", TodayLayout.tileColumns(1376.dp, size) <= maximum)
        assertEquals(376.dp to HLLayout.readableWidth, TodayLayout.heroReadWidth(376.dp) to TodayLayout.heroReadWidth(1300.dp))
        assertNull("the sentence is never cut", TodayLayout.leadLineLimit(isAccessibilitySize = false))
    }

    @Test
    fun `the card of the doses stands where it has something and the hero does not say it`() {
        fun shows(visible: Boolean = true, named: Boolean = false, scheduled: Int = 0, taken: Int = 0, history: Boolean = false) = TodayLayout.showsCompliance(visible, named, scheduled, taken, history)
        assertTrue(shows(scheduled = 2) && shows(history = true))
        assertFalse(shows() || shows(visible = false, scheduled = 2) || shows(named = true, scheduled = 2, history = true))
    }

    /** From `HomeComplianceServerTests`. */
    @Test
    fun `a dose marked on a loaded list reads the summary again, the first load does not`() {
        fun refreshes(from: DashboardIntakeSignature, to: DashboardIntakeSignature) = DashboardIntakeSignature.shouldRefreshSummary(from, to)
        assertFalse(refreshes(DashboardIntakeSignature(false, 0), DashboardIntakeSignature(true, 2)))
        assertTrue(refreshes(DashboardIntakeSignature(true, 1), DashboardIntakeSignature(true, 2)))
        assertFalse(refreshes(DashboardIntakeSignature(true, 2), DashboardIntakeSignature(true, 2)))
    }

    /** From `DashboardMetricsSectionStateTests` and `DashboardStructureBuild7Tests`. */
    @Test
    fun `a summary always shows, a failure without one offers another try, and a load draws the skeleton`() {
        fun state(summary: Boolean, error: Boolean, loading: Boolean) = DashboardMetricsSectionState.resolve(summary, error, loading)
        assertEquals(DashboardMetricsSectionState.content, state(summary = true, error = true, loading = false))
        assertEquals(DashboardMetricsSectionState.content, state(summary = true, error = false, loading = true))
        assertEquals(DashboardMetricsSectionState.error, state(summary = false, error = true, loading = false))
        for ((error, loading) in listOf(false to true, false to false, true to true)) assertEquals(DashboardMetricsSectionState.skeleton, state(false, error, loading))
    }

    /** From `RhythmEventsTileModelTests`. */
    @Test
    fun `without an event there is no card of the rhythm`() {
        assertNull(RhythmEventsTileModel.summary(emptyList()))
        val event = RhythmEventsDTO.Event(id = "a", type = "IRREGULAR_RHYTHM_NOTIFICATION", classification = "IRREGULAR", occurredAt = now, source = "WITHINGS", deviceType = "ScanWatch")
        assertEquals(2, RhythmEventsTileModel.summary(listOf(event, event.copy(id = "b")))?.count)
        assertTrue(RhythmEventsTileModel.summary(listOf(event))?.subtitle.orEmpty().isNotEmpty())
    }
}
