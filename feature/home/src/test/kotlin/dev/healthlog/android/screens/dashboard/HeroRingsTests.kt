package dev.healthlog.android.screens.dashboard

import androidx.compose.ui.unit.dp
import dev.healthlog.android.designsystem.DynamicTypeSize
import dev.healthlog.android.designsystem.HLLayout
import dev.healthlog.android.models.DailyMorning
import dev.healthlog.android.models.DashboardWidgetLayout
import dev.healthlog.android.models.HeroRingChoice
import dev.healthlog.android.models.HeroRingID
import dev.healthlog.android.models.ScoreRingID
import dev.healthlog.android.models.settingHeroRings
import dev.healthlog.android.screens.RuleTest
import dev.healthlog.android.screens.dashboard.HomeDFixtures.replacing
import dev.healthlog.android.screens.dashboard.TodayScoreTile.Score
import dev.healthlog.android.util.localized
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The rings of the start page: which stand, in which order, and how a line of them fits. The widgets have no such rings here. */
class HeroRingsTests : RuleTest() {
    private val json = """{
      "lead": { "rank": 8, "key": "in_range", "text": "Everything is in range.", "language": "en" }, "cards": [],
      "scores": {
        "sleep": { "ring": { "score": 64, "band": "yellow", "fresh": true, "asOfDay": "2026-11-27" }, "line": "6 h 05 min asleep", "shortLabel": "Sleep", "href": "/insights/scores/sleep" },
        "readiness": { "ring": { "score": 71, "band": "green", "fresh": true, "asOfDay": "2026-11-27" }, "line": null, "shortLabel": "Readiness", "href": "/insights/scores/readiness" },
        "recovery": { "ring": { "score": 58, "band": null, "fresh": true, "asOfDay": "2026-11-27" }, "line": "WHOOP", "shortLabel": "Recovery", "href": "/insights/scores/recovery" },
        "medications": { "ring": { "score": 67, "band": "yellow", "fresh": true, "asOfDay": "2026-11-27" }, "line": "2/3", "shortLabel": "Medications", "href": "/medications" },
        "cycle": { "ring": { "score": 43, "band": null, "fresh": true, "asOfDay": "2026-11-27" }, "line": "Day 12", "shortLabel": "Cycle", "href": "/cycle",
                   "cycle": { "day": 12, "phase": "FOLLICULAR", "nextStart": "2026-12-14" } } },
      "heroRings": {
        "chosen": ["CYCLE", "HEALTH_SCORE", "MED_COMPLIANCE", "READINESS", "RECOVERY_SCORE", "SLEEP_SCORE"],
        "shown": ["CYCLE", "HEALTH_SCORE", "MED_COMPLIANCE", "READINESS", "RECOVERY_SCORE"],
        "choices": ["HEALTH_SCORE", "SLEEP_SCORE", "READINESS", "RECOVERY_SCORE", "MED_COMPLIANCE", "CYCLE", "FUTURE_RING"] },
      "generatedAt": "2026-11-27T07:00:00.000Z" }"""
    private val morning get() = HomeDFixtures.morning(json)

    @Test
    fun `the rings and their scores come as delivered`() {
        val rings = checkNotNull(morning.heroRings)
        assertEquals(listOf(HeroRingID.cycle, HeroRingID.healthScore, HeroRingID.medCompliance, HeroRingID.readiness, HeroRingID.recovery), rings.shownRings)
        assertEquals(6, rings.chosenRings.size)
        assertTrue("FUTURE_RING" in rings.choices && rings.choiceRings.none { it.rawValue == "FUTURE_RING" })
        assertEquals("WHOOP" to "2/3", morning.scores?.recovery?.line to morning.scores?.medications?.line)
        assertEquals(DailyMorning.CycleFacts(day = 12, phase = "FOLLICULAR", nextStart = "2026-12-14"), morning.scores?.cycle?.cycle)
    }

    @Test
    fun `an older morning has none, and broken rings cost nothing else`() {
        val old = HomeDFixtures.morning()
        assertTrue(old.heroRings == null && old.scores?.recovery == null && old.scores?.cycle == null)
        val broken = HomeDFixtures.morning(json.replacing(""""shown": ["CYCLE"""", """"shownX": ["CYCLE""""))
        assertTrue(broken.heroRings == null && broken.scores?.sleep != null)
        assertNull(HomeDFixtures.morning(json.replacing(""""cycle": { "day": 12""", """"cycleX": { "day": 12""")).scores?.cycle)
    }

    @Test
    fun `with the key every offered ring may be chosen, and one always stays`() {
        val offered = HeroRingChoice.catalogue
        assertEquals(6 to 4, HeroRingChoice.maximum(heroRingsOpen = true, offered = offered) to HeroRingChoice.maximum(heroRingsOpen = false, offered = offered))
        assertEquals(3, ScoreRingID.maxSelected)
        val two = listOf(HeroRingID.healthScore, HeroRingID.sleepScore)
        assertEquals(two, HeroRingChoice.toggling(HeroRingID.cycle, two, maximum = 2))
        assertEquals(listOf(HeroRingID.readiness), HeroRingChoice.toggling(HeroRingID.readiness, listOf(HeroRingID.readiness), maximum = 6))
        assertTrue(HeroRingChoice.isOpen("daily.asks\ndashboard.hero-rings"))
        assertFalse(HeroRingChoice.isOpen("daily.asks") || HeroRingChoice.isOpen(null))
    }

    @Test
    fun `whoever never chose sees three rings`() {
        val none = HeroRingChoice.chosen(resolved = null, storedOrder = null)
        assertEquals(listOf(HeroRingID.healthScore, HeroRingID.sleepScore, HeroRingID.readiness), none)
        assertEquals(
            listOf(HeroRingID.healthScore, HeroRingID.medCompliance, HeroRingID.sleepScore),
            HeroRingChoice.chosen(resolved = null, storedOrder = listOf("HEALTH_SCORE", "MED_COMPLIANCE")),
        )
        assertEquals(HeroRingChoice.Fields(selected = listOf("SLEEP_SCORE", "READINESS"), order = listOf("HEALTH_SCORE", "SLEEP_SCORE", "READINESS")), HeroRingChoice.fields(none))
        assertEquals(3, HeroRingChoice.fields(emptyList()).order.size)
    }

    @Test
    fun `the chosen order survives the save`() {
        val layout = DashboardWidgetLayout(widgets = emptyList(), selectedScoreRings = listOf("READINESS"), heroRingOrder = listOf("HEALTH_SCORE", "READINESS"))
        val next = layout.settingHeroRings(listOf(HeroRingID.cycle, HeroRingID.readiness, HeroRingID.medCompliance, HeroRingID.healthScore, HeroRingID.recovery))
        assertEquals(listOf("CYCLE", "READINESS", "MED_COMPLIANCE", "HEALTH_SCORE", "RECOVERY_SCORE"), next.heroRingOrder)
        assertEquals(listOf("CYCLE", "READINESS", "MED_COMPLIANCE", "RECOVERY_SCORE"), next.selectedScoreRings)
        assertEquals(listOf("SLEEP_SCORE"), layout.settingHeroRings(listOf(HeroRingID.sleepScore)).heroRingOrder)
        val future = DashboardWidgetLayout(widgets = emptyList(), heroRingOrder = listOf("FUTURE_RING", "HEALTH_SCORE"))
        assertEquals("a ring of a later server is kept", listOf("READINESS", "FUTURE_RING"), future.settingHeroRings(listOf(HeroRingID.readiness)).heroRingOrder)
        val two = listOf(HeroRingID.healthScore, HeroRingID.readiness)
        assertEquals(two.reversed() to two, HeroRingChoice.moving(HeroRingID.readiness, by = -1, two) to HeroRingChoice.moving(HeroRingID.healthScore, by = -1, two))
    }

    @Test
    fun `the ring of the cycle is offered only where the server offers it`() {
        val offered = HeroRingChoice.offered(choices = morning.heroRings?.choiceRings, chosen = HeroRingChoice.defaultChosen)
        assertTrue(HeroRingID.cycle in offered)
        assertEquals(HeroRingID.cycle, HeroRingChoice.toggling(HeroRingID.cycle, HeroRingChoice.defaultChosen, maximum = offered.size).last())
        assertFalse(HeroRingID.cycle in HeroRingChoice.offered(choices = null, chosen = HeroRingChoice.defaultChosen))
        assertEquals(localized("Cycle"), HeroRingID.cycle.label)
    }

    @Test
    fun `the row draws what is shown, in its order`() {
        fun row(morning: DailyMorning, heroRings: Boolean) = TodayScoreRowPresentation.tiles(HomeDFixtures.digest(null), morning, shortLabels = false, heroRings = heroRings)
        val tiles = row(morning, heroRings = true)
        assertEquals(listOf(Score.cycle to "12", Score.health to "78", Score.medications to "2/3", Score.readiness to "71", Score.recovery to "58"), tiles.map { it.id to it.value })
        assertTrue(tiles[0].fraction == 0.43 && !tiles[0].isStale && "Day 12" in tiles[0].spokenBase)
        val usual = listOf(Score.health, Score.sleep, Score.readiness)
        assertEquals("without the key", usual, row(morning, heroRings = false).map { it.id })
        assertEquals("a morning kept from before", usual, row(HomeDFixtures.morning(), heroRings = true).map { it.id })
        for (ring in HeroRingID.entries) assertEquals(ring, Score.of(ring).ring)
    }

    // MARK: - The line

    @Test
    fun `up to three rings stand still at every width`() {
        for (width in listOf(0, 256, 329, 408, 434, 508, 637, 1000, 1344)) for (count in 1..3)
            assertEquals("$count at $width", TodayScoreRowLayout.Arrangement.Fits, TodayScoreRowLayout.arrangement(count, width.dp))
    }

    @Test
    fun `from four on a phone scrolls with three in sight and the next one at the edge`() {
        for (width in listOf(256, 329, 376)) for (count in 4..6) {
            val scrolls = TodayScoreRowLayout.arrangement(count, width.dp) as TodayScoreRowLayout.Arrangement.Scrolls
            assertEquals(3, scrolls.inView)
            assertTrue(scrolls.tileWidth >= TodayScoreRowLayout.scrollRingDiameter(width.dp))
        }
        for (width in listOf(329.dp, 376.dp)) {
            val tile = TodayScoreRowLayout.scrollTileWidth(width, inView = 3)
            val diameter = TodayScoreRowLayout.scrollRingDiameter(width)
            val fourth = HLLayout.cardInset + (tile + TodayScoreRowLayout.ringSpacing) * 3 + (tile - diameter) / 2
            val seen = width + HLLayout.cardInset * 2 - fourth
            assertTrue("$width: $seen", seen > 0.dp && seen < diameter / 2)
        }
    }

    @Test
    fun `a wide window keeps one still line where every ring fits`() {
        for (width in listOf(968, 1000, 1344)) assertEquals(TodayScoreRowLayout.Arrangement.Fits, TodayScoreRowLayout.arrangement(6, width.dp))
        assertEquals(TodayScoreRowLayout.Arrangement.Fits, TodayScoreRowLayout.arrangement(5, 712.dp))
        assertEquals(5, (TodayScoreRowLayout.arrangement(6, 712.dp) as TodayScoreRowLayout.Arrangement.Scrolls).inView)
        assertEquals(4, (TodayScoreRowLayout.arrangement(5, 605.dp) as TodayScoreRowLayout.Arrangement.Scrolls).inView)
    }

    @Test
    fun `the line of the server joins the name in a wide window, never on a phone`() {
        for (width in listOf(256, 376, 508, 584)) assertFalse("$width", TodayScoreRowLayout.showsLine(width.dp, DynamicTypeSize.large))
        for (width in listOf(616, 680, 968, 1216)) assertTrue("$width", TodayScoreRowLayout.showsLine(width.dp, DynamicTypeSize.large))
        assertFalse(TodayScoreRowLayout.showsLine(680.dp, DynamicTypeSize.accessibility3))
    }
}
