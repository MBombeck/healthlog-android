package dev.healthlog.android.screens.dashboard

import androidx.compose.ui.unit.dp
import dev.healthlog.android.designsystem.HLAdaptiveGrid
import dev.healthlog.android.designsystem.HLLayout
import dev.healthlog.android.designsystem.HLScoreBand
import dev.healthlog.android.designsystem.HLScoreRingTone
import dev.healthlog.android.models.DailyMorning
import dev.healthlog.android.screens.RuleTest
import dev.healthlog.android.screens.dashboard.HomeDFixtures.replacing
import dev.healthlog.android.screens.insights.WellnessScorePresentation
import dev.healthlog.android.util.AppLanguage
import dev.healthlog.android.util.Calendar
import dev.healthlog.android.util.localized
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The read of the morning: its sentence, its cards and the rings on them. */
class DailyMorningTests : RuleTest() {
    private val json = """{
      "lead": { "rank": 3, "key": "vital_outside", "text": "Resting heart rate averages 61 bpm today.", "language": "en" },
      "cards": [
        { "kind": "night", "ring": { "score": 81, "band": "green", "fresh": true, "asOfDay": "2026-11-26" }, "lines": [{ "text": "7 h 20 min, close to your usual", "href": null }],
          "sourceValues": [{ "source": "OURA", "label": "Oura sleep score", "value": 84, "scaleMax": 100, "measuredAt": "2026-11-26T05:40:00.000Z" }], "href": "/insights/scores/sleep" },
        { "kind": "today_different", "ring": { "score": null, "band": null, "fresh": false, "asOfDay": "2026-11-24" }, "lines": [{ "text": "Last 72 on Nov 24", "href": null }],
          "sourceValues": [{ "source": "POLAR", "label": "Polar Nightly Recharge", "value": 4, "scaleMax": 6, "measuredAt": "2026-11-26T06:02:00.000Z" }], "href": "/insights/scores/readiness" }],
      "generatedAt": "2026-11-26T07:00:00.000Z" }"""
    private val morning get() = HomeDFixtures.morning(json)
    private fun ring(score: Int?, band: String? = "green", fresh: Boolean = true) = DailyMorning.Ring(score, band, fresh, asOfDay = "2026-11-24")
    private fun card(ring: DailyMorning.Ring? = null, lines: List<String> = emptyList(), values: List<DailyMorning.SourceValue> = emptyList()) =
        DailyMorning.Card(kind = "today_different", ring = ring, lines = lines.map { DailyMorning.Line(it, null) }, sourceValues = values, href = "/insights")

    @Test
    fun `the morning comes as delivered`() {
        assertEquals(DailyMorning.Lead.Key.vitalOutside to 3, morning.lead.keyToken to morning.lead.rank)
        assertEquals(listOf(DailyMorning.Card.Kind.night, DailyMorning.Card.Kind.todayDifferent), morning.cards.map { it.kindToken })
        val (night, today) = morning.cards
        assertEquals(DailyMorning.Ring(81, "green", fresh = true, asOfDay = "2026-11-26"), night.ring)
        assertEquals("Oura sleep score" to 100.0, night.sourceValues.single().let { it.label to it.scaleMax })
        assertEquals(DailyMorning.Ring(null, null, fresh = false, asOfDay = "2026-11-24"), today.ring)
    }

    @Test
    fun `every key of the sentence has its rank, and a later one still reads`() {
        val keys = listOf("floor", "rest_mode", "coincident", "vital_outside", "sleep_pending", "source_quiet", "readiness", "night_notable", "in_range", "planned", "nothing")
        assertEquals(keys, DailyMorning.Lead.Key.entries.map { it.rawValue })
        assertEquals(keys.indices.toList(), DailyMorning.Lead.Key.entries.map { it.rank })
        val later = HomeDFixtures.morning(json.replacing("vital_outside", "something_new")).lead
        assertEquals(null to "something_new", later.keyToken to later.key)
    }

    @Test
    fun `a broken card is left out and the rest stands`() {
        val card = HomeDFixtures.morning(
            """{"lead":{"rank":10,"key":"nothing","text":"Nothing yet.","language":"en"},
             "cards":[{"ring":null},{"kind":"night","ring":null,"lines":[{"text":"Not here yet","href":null},{"href":null}],"sourceValues":[{"label":"Broken"}],"href":"/insights/scores/sleep"}],
             "generatedAt":"x"}""",
        ).cards.single()
        assertEquals(listOf("Not here yet"), card.lines.map { it.text })
        assertTrue(card.sourceValues.isEmpty() && card.ring == null)
    }

    @Test
    fun `a score of today shows its number and its band`() {
        val night = morning.cards[0]
        val ring = checkNotNull(night.ring)
        assertEquals("81" to 0.81, TodayMorningPresentation.ringValueText(ring) to TodayMorningPresentation.ringFraction(ring))
        assertEquals(HLScoreRingTone.Band(HLScoreBand.good), TodayMorningPresentation.ringTone(ring))
        assertEquals(localized("%@ %@ of 100", localized("Sleep score"), "81"), TodayMorningPresentation.ringAccessibilityLabel(night))
        assertEquals("rest mode", HLScoreRingTone.Neutral, TodayMorningPresentation.ringTone(ring(64, band = null)))
        assertEquals("no number", HLScoreRingTone.Empty, TodayMorningPresentation.ringTone(ring(null, band = null)))
    }

    @Test
    fun `a score that is not from today has no number, even when one was sent`() {
        for (ring in listOf(checkNotNull(morning.cards[1].ring), ring(72, "yellow", fresh = false))) {
            assertEquals("—" to 0.0, TodayMorningPresentation.ringValueText(ring) to TodayMorningPresentation.ringFraction(ring))
            assertEquals(HLScoreRingTone.NotToday, TodayMorningPresentation.ringTone(ring))
        }
        val today = morning.cards[1]
        val name = localized("Readiness")
        assertEquals(name, TodayMorningPresentation.title(today))
        assertEquals(listOf("Last 72 on Nov 24"), TodayMorningPresentation.lines(today))
        val spoken = TodayMorningPresentation.accessibilityLabel(today)
        assertTrue(spoken, spoken.startsWith("$name, ${localized("insights.derived.scoreRing.notToday")}. ") && "Last 72 on Nov 24" in spoken)
        assertEquals("the name is said once", 2, spoken.split(name).size)
    }

    @Test
    fun `an old score without a line names the day it rests on`() {
        val day = checkNotNull(WellnessScorePresentation.shortDayText("2026-11-24", Calendar(berlin), AppLanguage.current))
        assertEquals(listOf(localized("insights.score.valuesFrom %@", day)), TodayMorningPresentation.lines(card(ring(null, null, fresh = false)), Calendar(berlin)))
        assertTrue(TodayMorningPresentation.lines(card(ring(70)), Calendar(berlin)).isEmpty())
    }

    @Test
    fun `the score of a device stands on the scale of its maker`() {
        val card = morning.cards[1]
        val polar = card.sourceValues.single()
        assertEquals(localized("daily.morning.sourceValue %@ %@", "4", "6"), TodayMorningPresentation.sourceValueText(polar))
        assertTrue("4.5" in TodayMorningPresentation.sourceValueText(polar.copy(value = 4.5)))
        assertTrue("Polar Nightly Recharge" in TodayMorningPresentation.accessibilityLabel(card))
        val alone = card(values = listOf(polar))
        assertEquals(localized("daily.morning.differentToday") to null, TodayMorningPresentation.title(alone) to TodayMorningPresentation.ringAccessibilityLabel(alone))
        assertEquals(localized("Last night"), TodayMorningPresentation.title(morning.cards[0]))
    }

    @Test
    fun `a card opens its page, and a path without one opens nothing`() {
        val expected = mapOf(
            "/insights/scores/sleep" to TodayHeroActionRoute.InsightsOverview, "/insights/recovery" to TodayHeroActionRoute.Insights("recovery"),
            "/insights" to TodayHeroActionRoute.InsightsOverview, "/insights?tab=signals" to TodayHeroActionRoute.InsightsOverview,
            "/insights/sleep" to TodayHeroActionRoute.Insights("sleep"), "/settings/integrations" to TodayHeroActionRoute.None, "" to TodayHeroActionRoute.None,
            "/insightsfoo" to TodayHeroActionRoute.None,
        )
        assertEquals(expected, expected.mapValues { TodayMorningPresentation.route(it.key) })
    }

    @Test
    fun `two cards stand side by side only in a wide window`() {
        fun columns(width: Int) = HLAdaptiveGrid.columns(width.dp, TodayMorningPresentation.cardMinimumWidth, 2, HLLayout.cardGap)
        for (width in listOf(320, 402, 540, 700)) assertEquals("$width", 1, columns(width))
        for (width in listOf(834, 1032, 1376)) assertEquals("$width", 2, columns(width))
    }
}
