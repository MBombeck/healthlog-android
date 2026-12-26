package dev.healthlog.android.screens.insights

import dev.healthlog.android.designsystem.HLScoreBand
import dev.healthlog.android.designsystem.HLScoreRingTone
import dev.healthlog.android.models.AnalyticsHealthScoreEnvelope
import dev.healthlog.android.models.DerivedMetricDTO
import dev.healthlog.android.models.ScoreDetail
import dev.healthlog.android.screens.RuleTest
import dev.healthlog.android.screens.insights.sub.InsightsHealthScoreContent
import dev.healthlog.android.screens.insights.sub.InsightsScoreTileModel
import dev.healthlog.android.screens.insights.sub.ScoreDetailModel
import dev.healthlog.android.screens.insights.sub.ScoreTimelineModel
import dev.healthlog.android.util.HLNumberFormat
import dev.healthlog.android.util.hlJson
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** One rule for the band of a part, and the ring of the tile on every page. */
class ScoreUnifyTests : RuleTest() {
    private fun part(key: String, value: String) = """{"key":"$key","value":$value,"weight":0.3,"observed":null,"usual":null,"valuesRoute":null}"""

    private fun bands(criteria: String, vararg parts: String, metric: String = "READINESS", own: Map<String, String> = emptyMap()): Map<String, HLScoreBand?> {
        val detail = hlJson.decodeFromString<ScoreDetail>(
            """{"metric":"$metric","day":"2026-11-29","today":"2026-11-29","score":72,"band":"green","coverage":{"present":3,"required":5},"comparison":{"mean30":80},"withheld":[],
                "components":[${parts.joinToString(",")}],"days":[{"day":"2026-11-29","value":72}],"method":{"origin":"computed","inputs":[],"criteria":$criteria,"minimum":{"count":2,"of":5},
                "standard":{"name":"HealthLog 1.50","url":"https://healthlog.dev/scores"}}}""",
        )
        return ScoreTimelineModel.page(metric, "x", selectedDay = detail.day, answer = ScoreTimelineModel.DayAnswer.Loaded(detail), frame = detail, fallbackToday = detail.today, partBands = own)
            .factors.associate { it.id to it.band }
    }

    private val readiness = arrayOf(part("rhr", "100"), part("hrv", "69.6"), part("sleep", "62"), part("mood", "31"))

    @Test
    fun `a part takes the band that holds its number as it is shown`() {
        val criteria = """[{"range":{"min":70,"max":100},"band":"green"},{"range":{"min":50,"max":69},"band":"yellow"},{"range":{"min":0,"max":49},"band":"red"}]"""
        assertEquals(mapOf("rhr" to HLScoreBand.good, "hrv" to HLScoreBand.good, "sleep" to HLScoreBand.fair, "mood" to HLScoreBand.low), bands(criteria, *readiness))
        assertTrue("the number of a device has no bands", bands("[]", *readiness).values.all { it == null })
    }

    @Test
    fun `a part of the health score takes the band of its report before the one of its number`() {
        val criteria = """[{"range":{"min":70,"max":100},"band":"green"},{"range":{"min":0,"max":69},"band":"red"}]"""
        assertEquals(
            listOf(HLScoreBand.good, HLScoreBand.low, null),
            bands(criteria, part("BLOOD_PRESSURE", "84"), part("ACTIVITY", "91"), part("SLEEP", "null"), metric = "HEALTH_SCORE", own = mapOf("ACTIVITY" to "red", "SLEEP" to "green")).values.toList(),
        )
        val report = hlJson.decodeFromString<AnalyticsHealthScoreEnvelope>(
            """{"healthScore":{"pillars":[
                {"id":"BLOOD_PRESSURE","domain":"cardiometabolic","result":{"status":"ok","value":{"score":84,"band":"green","observed":{}}}},
                {"id":"ACTIVITY","domain":"lifestyle","result":{"status":"ok","value":{"score":91,"band":"red","observed":{}}}},
                {"id":"SLEEP","domain":"lifestyle","result":{"status":"ok","value":{"score":61,"observed":{}}}}]},"summaries":{}}""",
        ).healthScore
        assertEquals(mapOf("BLOOD_PRESSURE" to "green", "ACTIVITY" to "red"), InsightsHealthScoreContent.pillarBands(report))
    }

    @Test
    fun `a coloured number is spoken with the word of its band`() {
        val factor = ScoreTimelineModel.Factor(id = "rhr", label = "Resting pulse", valueText = "96", band = HLScoreBand.good)
        assertEquals("Resting pulse, 96, ${HLScoreBand.good.word()}", factor.spokenLabel)
        assertEquals("Resting pulse, 96", factor.copy(band = null).spokenLabel)
    }

    private fun derived(metric: String, value: String) = hlJson.decodeFromString<DerivedMetricDTO>(
        """{"metric":"$metric","status":"ok","value":$value,"coverage":{"requiredInputs":2,"presentInputs":2,"historyDays":30,"missing":[]},"confidence":{"score":90,"band":"high"},
            "provenance":{"inputs":["hrv"],"source":"DAY","windowDays":30,"computedAt":"2026-11-30T06:00:00Z"},"reason":null}""",
    )

    @Test
    fun `stress and recovery open with the ring of their tile`() {
        val stress = checkNotNull(ScoreDetailModel.derived(derived("STRESS_SCORE", """{"score":71,"band":"red","origin":"estimate","series":[60,71]}"""), assessment = null, contract = true).ring)
        assertEquals(Triple("71", HLScoreRingTone.Band(HLScoreBand.low), true), Triple(stress.value, stress.tone, stress.isLoad))
        val recovery = checkNotNull(ScoreDetailModel.derived(derived("RECOVERY_SCORE", """{"score":83,"band":"green","origin":"device","deviceSource":"WHOOP"}"""), assessment = null, contract = true).ring)
        assertEquals("83" to HLScoreRingTone.Band(HLScoreBand.good), recovery.value to recovery.tone)
    }

    @Test
    fun `the strain of a device stands on the scale of the device in a neutral ring`() {
        val strain = derived("STRAIN_SCORE", """{"score":59,"band":"yellow","origin":"device","deviceSource":"WHOOP","device":{"value":12.4,"scaleMax":21}}""")
        val model = ScoreDetailModel.derived(strain, assessment = null, contract = true)
        val ring = checkNotNull(model.ring)
        assertEquals(HLScoreRingTone.Neutral to HLNumberFormat.decimal(12.4, 1), ring.tone to ring.value)
        assertEquals(12.4 / 21, ring.fraction, 0.0001)
        val tile = InsightsScoreTileModel.derived(strain, contract = true).dial as InsightsScoreTileModel.Dial.Score
        assertEquals(Triple(tile.fraction, tile.value, tile.tone), Triple(ring.fraction, ring.value, ring.tone))
        assertNotNull(model.origin.label)
        assertFalse(ScoreDetailModel.Section.explanation in model.sections)
    }
}
