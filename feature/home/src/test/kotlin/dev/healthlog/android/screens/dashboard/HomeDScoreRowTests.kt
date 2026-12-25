package dev.healthlog.android.screens.dashboard

import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.healthlog.android.designsystem.DynamicTypeSize
import dev.healthlog.android.designsystem.HLLayout
import dev.healthlog.android.designsystem.HLPage
import dev.healthlog.android.designsystem.HLPageWidth
import dev.healthlog.android.designsystem.HLScoreBand
import dev.healthlog.android.designsystem.HLScoreRingTone
import dev.healthlog.android.models.DailyDigest
import dev.healthlog.android.models.DailyMorning
import dev.healthlog.android.screens.RuleTest
import dev.healthlog.android.screens.dashboard.HomeDFixtures.replacing
import dev.healthlog.android.screens.dashboard.TodayScoreTile.Score
import dev.healthlog.android.screens.insights.InsightsDerivedCopy
import dev.healthlog.android.util.localized
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The row of the scores: which tiles, what they say, and how wide their rings are. */
class HomeDScoreRowTests : RuleTest() {
    private fun tiles(digest: DailyDigest? = HomeDFixtures.digest(null), morning: DailyMorning? = HomeDFixtures.morning(), short: Boolean = false) =
        TodayScoreRowPresentation.tiles(digest, morning, shortLabels = short)

    @Test
    fun `the health score, the sleep and the readiness, in that order`() {
        val (health, sleep, readiness) = tiles()
        assertEquals(listOf(Score.health, Score.sleep, Score.readiness), tiles().map { it.id })
        assertEquals("78", health.value)
        assertEquals(HLScoreRingTone.Band(HLScoreBand.good), health.tone)
        assertEquals("64" to 0.64, sleep.value to sleep.fraction)
        assertEquals(HLScoreRingTone.Band(HLScoreBand.fair), sleep.tone)
        assertEquals(listOf(null, "6 h 05 min asleep", null), listOf(health.line, sleep.line, readiness.line))
        assertTrue("6 h 05 min asleep" in sleep.spokenLabel(showingLine = true))
        assertFalse("6 h 05 min asleep" in sleep.spokenLabel)
        assertEquals(listOf(null, "SLEEP_SCORE", "READINESS"), tiles().map { it.id.derivedMetric })
    }

    private val labelled = HomeDFixtures.morningJSON
        .replacing(""""line": "6 h 05 min asleep",""", """"line": "6 h 05 min asleep", "shortLabel": "Schlafscore",""")
        .replacing(""""line": "Last 81 on Nov 24",""", """"line": "Last 81 on Nov 24", "shortLabel": "Bereitschaft",""")

    @Test
    fun `the short names of the server stand only with its key`() {
        val digest = HomeDFixtures.digestOf(HomeDFixtures.digestJSON(null).replacing(""""numberBand": "green" }""", """"numberBand": "green", "shortLabel": "Gesundheit" }"""))
        val morning = HomeDFixtures.morning(labelled)
        assertEquals(listOf("Gesundheit", "Schlafscore", "Bereitschaft"), tiles(digest, morning, short = true).map { it.shortName })
        assertTrue(tiles(digest, morning, short = true).first().spokenLabel.startsWith(TodayHeroCopy.scoreLabel))
        assertEquals(TodayHeroCopy.scoreLabel, tiles(morning = morning, short = true).first().shortName)
        val names = listOf(TodayHeroCopy.scoreLabel, InsightsDerivedCopy.title("SLEEP_SCORE"), InsightsDerivedCopy.title("READINESS"))
        assertEquals(names, tiles(digest, morning).map { it.shortName })
        val blank = HomeDFixtures.morning(labelled.replacing("Schlafscore", "  "))
        assertNull(blank.scores?.sleep?.shortLabel)
    }

    @Test
    fun `a score that is not from today has a dash, no band and no number, even when one was sent`() {
        for (morning in listOf(HomeDFixtures.morningJSON, HomeDFixtures.morningJSON.replacing(""""score": null, "band": null""", """"score": 81, "band": "green""""))) {
            val readiness = tiles(morning = HomeDFixtures.morning(morning)).last()
            assertTrue(readiness.isStale)
            assertEquals(HLScoreRingTone.NotToday, readiness.tone)
            assertEquals("—" to 0.0, readiness.value to readiness.fraction)
            assertEquals("${readiness.name}, ${localized("insights.derived.scoreRing.notToday")}. Last 81 on Nov 24", readiness.spokenLabel)
        }
        assertTrue(tiles().dropLast(1).none { it.isStale })
    }

    @Test
    fun `no score, no tile`() {
        val noScore = HomeDFixtures.digestOf(HomeDFixtures.digestJSON(null).replacing("""{ "value": 78, "band": "green", "delta": 1, "numberBand": "green" }""", "null"))
        assertEquals(listOf(Score.sleep, Score.readiness), tiles(noScore).map { it.id })
        assertEquals(listOf(Score.health), tiles(morning = null).map { it.id })
        assertTrue(tiles(null, null).isEmpty())
    }

    @Test
    fun `a score without a band keeps its number in the neutral ink`() {
        val sleep = tiles(null, HomeDFixtures.morning(HomeDFixtures.morningJSON.replacing(""""score": 64, "band": "yellow"""", """"score": 64, "band": null"""))).first()
        assertEquals(HLScoreRingTone.Neutral to "64", sleep.tone to sleep.value)
    }

    // MARK: - The rings the person chose, from `HeroRingsTests`

    private val chosen = HomeDFixtures.morningJSON.replacing(
        """"generatedAt"""",
        """"heroRings":{"chosen":["CYCLE","MED_COMPLIANCE","SLEEP_SCORE"],"shown":["CYCLE","MED_COMPLIANCE","SLEEP_SCORE","LATER"],"choices":["HEALTH_SCORE","SLEEP_SCORE"]},"generatedAt"""",
    ).replacing(
        """"readiness": {""",
        """"medications":{"ring":{"score":67,"band":null,"fresh":true,"asOfDay":"2026-11-27"},"line":"2/3","href":"/medications"},
           "cycle":{"ring":{"score":43,"band":null,"fresh":true,"asOfDay":"2026-11-27"},"line":"Day 12, follicular","href":"/cycle","cycle":{"day":12,"phase":"FOLLICULAR","nextStart":null}},
           "readiness": {""",
    )

    @Test
    fun `the chosen rings stand in their order, with the count and the day in their middle`() {
        val morning = HomeDFixtures.morning(chosen)
        val row = TodayScoreRowPresentation.tiles(HomeDFixtures.digest(null), morning, shortLabels = false, heroRings = true)
        assertEquals(listOf(Score.cycle to "12", Score.medications to "2/3", Score.sleep to "64"), row.map { it.id to it.value })
        assertTrue(row.first().spokenLabel.contains("Day 12, follicular"))
        // The field without the key of the server changes nothing.
        assertEquals(listOf(Score.health, Score.sleep, Score.readiness), TodayScoreRowPresentation.tiles(HomeDFixtures.digest(null), morning, shortLabels = false, heroRings = false).map { it.id })
    }

    // MARK: - Sizes

    private fun row(window: Int): Dp = HLPage.contentWidth(window.dp, HLPageWidth.surface) - HLLayout.cardInset * 2

    @Test
    fun `a card of rings at every width, one under the other at the largest text`() {
        for (size in listOf(DynamicTypeSize.xSmall, DynamicTypeSize.large, DynamicTypeSize.xxxLarge)) assertEquals(TodayScoreRowLayout.Form.row, TodayScoreRowLayout.form(size))
        for (size in listOf(DynamicTypeSize.accessibility1, DynamicTypeSize.accessibility5)) assertEquals(TodayScoreRowLayout.Form.lines, TodayScoreRowLayout.form(size))
        for (window in listOf(375, 402, 440, 669, 1376)) assertEquals("$window", 84.dp, TodayScoreRowLayout.ringDiameter(row(window), count = 3))
        val narrow = TodayScoreRowLayout.ringDiameter(row(320), count = 3)
        assertTrue(narrow < 84.dp && narrow * 3 + TodayScoreRowLayout.ringSpacing * 2 <= row(320))
        assertEquals(84.dp, TodayScoreRowLayout.ringDiameter(row(320), count = 2))
        assertEquals(84.dp, TodayScoreRowLayout.ringDiameter(0.dp, count = 3))
    }
}
