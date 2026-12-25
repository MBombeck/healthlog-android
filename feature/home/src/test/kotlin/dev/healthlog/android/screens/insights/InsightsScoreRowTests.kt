package dev.healthlog.android.screens.insights

import dev.healthlog.android.designsystem.HLScoreBand
import dev.healthlog.android.designsystem.HLScoreRingTone
import dev.healthlog.android.models.DerivedMetricDTO
import dev.healthlog.android.models.HealthScore
import dev.healthlog.android.models.cycle.CycleVerdictDTO
import dev.healthlog.android.screens.RuleTest
import dev.healthlog.android.screens.insights.sub.InsightsScoreHead
import dev.healthlog.android.screens.insights.sub.InsightsScoreTileModel
import dev.healthlog.android.screens.insights.sub.ScoreDetailModel
import dev.healthlog.android.util.hlJson
import dev.healthlog.android.util.localized
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** A score as the server sends it; [value] holds the further fields of the value. */
internal fun score(metric: String, score: Double = 78.0, band: String? = "green", value: String = "", reason: String? = null): DerivedMetricDTO = hlJson.decodeFromString(
    """{"metric":"$metric","status":"ok","value":{"score":$score${band?.let { ""","band":"$it"""" }.orEmpty()}${if (value.isEmpty()) "" else ",$value"}},
        "coverage":{"requiredInputs":2,"presentInputs":2,"historyDays":30,"missing":[]},"confidence":{"score":80,"band":"high"},
        "provenance":{"inputs":[],"source":"DAY","windowDays":30,"computedAt":"2026-11-30T06:00:00Z"},"reason":${reason?.let { "\"$it\"" }}}""",
)

/** The row at the head of the insights. */
class InsightsScoreRowTests : RuleTest() {
    private val health = hlJson.decodeFromString<HealthScore>("""{"score":74,"band":"green","delta":null}""")
    private val verdict = hlJson.decodeFromString<CycleVerdictDTO>(
        """{"state":"IN_CYCLE","dayOfCycle":14,"cycleLength":28,"phase":"OVULATORY","spans":[{"phase":"MENSTRUAL","fraction":0.18},{"phase":"FOLLICULAR","fraction":0.29},
            {"phase":"OVULATORY","fraction":0.07},{"phase":"LUTEAL","fraction":0.46}],"cycleStartDate":"2026-06-01","overdueDays":null,"daysUntilNext":14,
            "fertileWindow":{"start":null,"end":null,"active":false}}""",
    )
    private val device = """"device":{"value":12.4,"scaleMax":21},"origin":"device""""

    private fun tile(dto: DerivedMetricDTO, contract: Boolean = true, shortLabels: Boolean = false) = InsightsScoreTileModel.derived(dto, contract, shortLabels)

    private fun dial(fraction: Double, value: String?, tone: HLScoreRingTone, isLoad: Boolean = false) = InsightsScoreTileModel.Dial.Score(fraction, value, tone, isLoad)

    @Test
    fun `a score with a band is a ring in the band, its number and no line`() {
        for ((band, tone) in listOf("green" to HLScoreBand.good, "yellow" to HLScoreBand.fair, "red" to HLScoreBand.low)) {
            val tile = tile(score("READINESS", band = band))
            assertEquals(dial(0.78, "78", HLScoreRingTone.Band(tone)), tile.dial)
            assertNull(tile.line)
        }
        assertEquals(dial(0.74, "74", HLScoreRingTone.Band(HLScoreBand.good)), InsightsScoreTileModel.health(health, shortLabels = false).dial)
    }

    @Test
    fun `a score without a band is a neutral ring, and its page says that it is an estimate`() {
        val dto = score("STRESS_SCORE", 38.0, band = null, value = """"origin":"estimate"""")
        assertEquals(dial(0.38, "38", HLScoreRingTone.Neutral, isLoad = true), tile(dto).dial)
        assertNull(tile(dto).line)
        assertEquals(localized("insights.scores.origin.estimate"), ScoreDetailModel.derived(dto, assessment = null, contract = true).origin.label)
    }

    @Test
    fun `a score of an earlier day shows no number and says the last one only aloud`() {
        val tile = tile(score("RECOVERY_SCORE", 81.0, value = """"fresh":false,"asOfDay":"2026-11-24""""))
        assertEquals(dial(0.0, null, HLScoreRingTone.NotToday), tile.dial)
        assertEquals(localized("insights.derived.scoreRing.notToday"), tile.line)
        assertTrue(tile.spokenLabel, "81" in tile.spokenLabel)
    }

    @Test
    fun `the strain of a device keeps the scale of the device`() {
        val tile = tile(score("STRAIN_SCORE", 59.0, "yellow", device))
        assertEquals(dial(12.4 / 21, "12.4", HLScoreRingTone.Neutral, isLoad = true), tile.dial)
        assertEquals(localized("insights.scores.origin.device"), tile.line)
        assertTrue(tile.spokenLabel, "21" in tile.spokenLabel)
        assertEquals("a server before the key", tile.line, tile(score("STRAIN_SCORE", 59.0, "yellow", """"device":{"value":12.4,"scaleMax":21}"""), contract = false).line)
    }

    @Test
    fun `the cycle has its own dial with the day in it`() {
        val tile = checkNotNull(InsightsScoreTileModel.cycle(verdict, prediction = null, stillLearning = false))
        assertEquals("Day 14 of 28", tile.line)
        val dial = tile.dial as InsightsScoreTileModel.Dial.Cycle
        assertEquals("14", dial.day)
        assertEquals("", dial.ring.centerTitle)
        assertEquals(InsightsScoreTileModel.Destination.Cycle, tile.destination)
        val learning = checkNotNull(InsightsScoreTileModel.cycle(verdict, prediction = null, stillLearning = true))
        assertEquals(tile.spokenLabel, learning.spokenLabel)
        assertNull("no day, no tile", InsightsScoreTileModel.cycle(verdict.copy(dayOfCycle = null), prediction = null, stillLearning = false))
    }

    @Test
    fun `the row has its order, and the cycle never stands alone`() {
        val cycle = InsightsScoreTileModel.cycle(verdict, prediction = null, stillLearning = false)
        assertTrue(InsightsScoreHead.tiles(emptyList(), healthScore = null, cycle = cycle).isEmpty())
        val tiles = InsightsScoreHead.tiles(listOf(score("STRESS_SCORE"), score("SLEEP_SCORE"), score("READINESS")), health, InsightsScoreHead.optionalIDs, cycle, contract = true, shortLabels = false)
        assertEquals(listOf("READINESS", "SLEEP_SCORE", "HEALTH_SCORE", "STRESS_SCORE", "CYCLE"), tiles.map { it.id })
        assertEquals("not chosen", listOf("READINESS"), InsightsScoreHead.tiles(listOf(score("STRESS_SCORE"), score("READINESS")), healthScore = null, contract = true, shortLabels = false).map { it.id })
        assertEquals(InsightsScoreTileModel.Destination.Score(InsightsScoreCardDetail.HealthScore), tiles[2].destination)
    }

    @Test
    fun `a tile speaks its name, its number and its band`() {
        assertEquals("${InsightsDerivedCopy.title("READINESS")} 78 of 100, ${HLScoreBand.good.word(isLoad = false)}", tile(score("READINESS")).spokenLabel)
        assertTrue(tile(score("STRESS_SCORE", 84.0, "red")).spokenLabel.endsWith(", ${HLScoreBand.low.word(isLoad = true)}"))
    }

    @Test
    fun `the short name of the server counts only where the server names the key`() {
        val named = score("SLEEP_SCORE", value = """"shortLabel":"Sleep, short"""")
        val title = InsightsDerivedCopy.title("SLEEP_SCORE")
        assertEquals("Sleep, short", tile(named, shortLabels = true).name)
        assertTrue("aloud it keeps its full name", tile(named, shortLabels = true).statement.startsWith(title))
        assertEquals(title, tile(named, shortLabels = false).name)
        for (odd in listOf("", """"shortLabel":null""", """"shortLabel":"  """", """"shortLabel":7""", """"shortLabel":{"de":"x"}""")) {
            val dto = score("SLEEP_SCORE", value = odd)
            assertEquals(odd, 78.0, dto.value?.score)
            assertEquals(odd, title, tile(dto, shortLabels = true).name)
        }
        assertEquals("Health", InsightsScoreTileModel.health(hlJson.decodeFromString("""{"score":74,"band":"green","delta":null,"shortLabel":"Health"}"""), shortLabels = true).name)
        assertEquals(localized("Health score"), InsightsScoreTileModel.health(hlJson.decodeFromString("""{"score":74,"band":"green","delta":null,"shortLabel":[1]}"""), shortLabels = true).name)
    }
}
