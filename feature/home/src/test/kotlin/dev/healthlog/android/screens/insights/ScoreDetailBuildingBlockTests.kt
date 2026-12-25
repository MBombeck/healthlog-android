package dev.healthlog.android.screens.insights

import dev.healthlog.android.models.DerivedMetricDTO
import dev.healthlog.android.models.HealthScore
import dev.healthlog.android.models.MetricKind
import dev.healthlog.android.screens.RuleTest
import dev.healthlog.android.screens.insights.sub.ScoreDetailModel
import dev.healthlog.android.util.hlJson
import dev.healthlog.android.util.localized
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The one page of all scores. */
class ScoreDetailBuildingBlockTests : RuleTest() {
    private val assessment = DerivedMetricDTO.Assessment(text = "Your score is at 70 today.", source = null, updatedAt = null)
    private val readiness = """"components":[{"key":"hrv","value":82,"weight":0.35},{"key":"rhr","value":74,"weight":0.25},{"key":"sleep","value":69,"weight":0.25},{"key":"mood","value":60,"weight":0.15}]"""
    private val sleep = """"subScores":[{"key":"sufficiency","value":72,"weight":0.3},{"key":"efficiency","value":81,"weight":0.25},{"key":"consistency","value":null,"weight":0.45,"gap":"no_main_sleep"}]"""

    private fun page(metric: String, value: String = "", contract: Boolean = true, assessment: DerivedMetricDTO.Assessment? = null) =
        ScoreDetailModel.derived(score(metric, 70.0, value = value), assessment, contract = contract)

    @Test
    fun `the page says what the day is like, what counts and what the score is`() {
        val page = page("SLEEP_SCORE", sleep, assessment = assessment)
        assertEquals(listOf(ScoreDetailModel.Section.explanation, ScoreDetailModel.Section.contributors, ScoreDetailModel.Section.whatIs), page.sections)
        assertEquals(listOf(assessment.text), page.explanation)
        assertEquals("What counts here", page.contributorsHeading)
        assertEquals(listOf("sufficiency", "efficiency", "consistency"), page.rows.map { it.id })
        assertEquals("Weighting: 30%", page.rows[0].detail)
        assertEquals("72", page.rows[0].valueText)
        assertNull(page.rows[2].valueText)
        assertEquals(localized("sleep.score.gap.noMainSleep"), page.rows[2].detail)
    }

    @Test
    fun `a source without parts says so in a sentence, with or without the key`() {
        val whoop = page("RECOVERY_SCORE", """"origin":"device","deviceSource":"WHOOP"""")
        assertTrue(whoop.rows.isEmpty())
        assertEquals(ScoreOrigin.device, whoop.origin)
        assertEquals(listOf(localized("insights.scores.deviceNoFactors")), whoop.breakdownNote)
        assertEquals(listOf(ScoreDetailModel.Section.breakdownNote, ScoreDetailModel.Section.whatIs), whoop.sections)
        val stress = page("STRESS_SCORE", """"origin":"estimate"""")
        assertEquals(listOf(localized("insights.scores.estimateNoFactors"), localized("insights.stress.method")), stress.breakdownNote)
        assertEquals(stress, page("STRESS_SCORE", contract = false))
        val strain = page("STRAIN_SCORE", """"device":{"value":12.4,"scaleMax":21},"origin":"device","deviceSource":"WHOOP"""")
        assertEquals(localized("insights.strain.deviceSource"), strain.breakdownNote.last())
        assertTrue("21" in strain.breakdownNote.first())
    }

    @Test
    fun `a part leads to its metric, and the mood to its page where there is one`() {
        val rows = page("RECOVERY_SCORE", """$readiness,"origin":"computed"""").rows
        assertEquals(ScoreDetailModel.Target.Metric(MetricKind.hrv), rows[0].target)
        assertEquals(ScoreDetailModel.Target.Mood, rows[3].target)
        assertNull(ScoreDetailModel.derived(score("READINESS", value = readiness), assessment = null, canOpenMood = false).rows[3].target)
    }

    @Test
    fun `a score of an earlier day keeps its parts and loses the words of today`() {
        val page = page("READINESS", """$readiness,"fresh":false,"asOfDay":"2026-11-24"""", assessment = assessment)
        assertTrue(page.explanation.isEmpty())
        assertFalse("the day stands over the rows", page.contributorsHeading == "What counts here")
    }

    /** From `ScoreMissingShareTests` of build 365. */
    @Test
    fun `the shares add up, and a part that only takes points off says so`() {
        val named = """"components":[{"key":"hrv","value":82,"weight":0.5},{"key":"spo2","value":40,"weight":0},{"key":"something_new","value":60,"weight":0.5}]"""
        val rows = page("READINESS", named).rows
        assertEquals("Other values", rows.last().label)
        assertEquals("Weighting: 50%", rows.last().detail)
        assertNull(rows.last().valueText)
        assertFalse("a part this app cannot name shows no word of the server", rows.any { "something" in it.label })
        assertEquals("Can only lower the score", rows.first { it.id == "spo2" }.detail)
    }

    @Test
    fun `the course needs two values, and stands before the words about the score`() {
        assertNull(page("READINESS").course)
        assertNull(page("READINESS", """"series":[70]""").course)
        val page = page("READINESS", """"series":[70,72,69]""")
        assertEquals(30, page.course?.windowDays)
        assertEquals(listOf(ScoreDetailModel.Section.course, ScoreDetailModel.Section.whatIs), page.sections.takeLast(2))
    }

    @Test
    fun `the parts of the health score are its rows, and its band has the words of the server`() {
        val score = hlJson.decodeFromString<HealthScore>(
            """{"score":81,"band":"yellow","delta":3,"composition":["BLOOD_PRESSURE","SLEEP","ACTIVITY"],"bandSetter":"BLOOD_PRESSURE","bandSetterLine":"Blood pressure: outside the reference range"}""",
        )
        val page = ScoreDetailModel.health(score, report = null, restModeLine = "Rest")
        assertEquals(3, page.rows.size)
        assertTrue(page.rows.all { it.valueText == null && it.fraction == null })
        assertEquals("Blood pressure: outside the reference range", page.explanation.first())
        assertTrue("Rest" in page.explanation)
        assertNotNull(page.ring)
    }
}
