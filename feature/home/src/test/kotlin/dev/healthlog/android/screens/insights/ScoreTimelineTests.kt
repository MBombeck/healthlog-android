package dev.healthlog.android.screens.insights

import dev.healthlog.android.designsystem.HLScoreBand
import dev.healthlog.android.designsystem.HLScoreRingTone
import dev.healthlog.android.designsystem.HLTimeFormat
import dev.healthlog.android.models.MetricKind
import dev.healthlog.android.models.ScoreDetail
import dev.healthlog.android.screens.RuleTest
import dev.healthlog.android.screens.insights.sub.ScoreDetailModel
import dev.healthlog.android.screens.insights.sub.ScoreTimelineModel
import dev.healthlog.android.util.UserDefaults
import dev.healthlog.android.util.hlJson
import dev.healthlog.android.util.localized
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The page "History" of a score. */
class ScoreTimelineTests : RuleTest() {
    private val parts = """[{"key":"rhr","value":100,"weight":0.25,"observed":{"value":54,"unit":"bpm","asOf":"2026-11-29","label":null},"usual":{"value":58},"valuesRoute":"/insights/resting-pulse"},
        {"key":"sleep","value":79,"weight":0.2,"observed":{"value":79,"unit":"score","asOf":"2026-11-29","label":null},"usual":{"value":75},"valuesRoute":null},
        {"key":"mood","value":44.6,"weight":0.15,"observed":null,"usual":null,"valuesRoute":null}]"""
    private val bands = """[{"range":{"min":70,"max":100},"band":"green"},{"range":{"min":50,"max":69},"band":"yellow"},{"range":{"min":0,"max":49},"band":"red"}]"""

    private fun detail(metric: String = "READINESS", withheld: String = "[]", components: String = parts, criteria: String = bands): ScoreDetail = hlJson.decodeFromString(
        """{"metric":"$metric","day":"2026-11-29","today":"2026-11-29","score":88,"band":"green","coverage":{"present":3,"required":5},"comparison":{"mean30":80},"withheld":$withheld,
            "components":$components,"days":[${(1..29).joinToString(",") { """{"day":"2026-11-${"%02d".format(it)}","value":${70 + it % 10}}""" }}],
            "method":{"origin":"computed","inputs":[{"key":"rhr","weight":0.25,"window":{"unit":"night","count":1,"against":30}},{"key":"mood","weight":0.15,"window":{"unit":"day","count":7,"against":null}},
                {"key":"sleep","weight":null,"window":{"unit":"night","count":1,"against":null}}],"criteria":$criteria,"minimum":{"count":2,"of":5},
                "standard":{"name":"HealthLog 1.50","url":"https://healthlog.dev/scores"}}}""",
    )

    private fun page(answer: ScoreTimelineModel.DayAnswer, day: String = "2026-11-29", metric: String = "READINESS", bands: Map<String, String> = emptyMap()) =
        ScoreTimelineModel.page(metric, "Readiness", selectedDay = day, answer = answer, frame = detail(metric), fallbackToday = "2026-11-29", partBands = bands)

    private fun loaded(detail: ScoreDetail = detail()) = ScoreTimelineModel.DayAnswer.Loaded(detail)

    @Test
    fun `five scores have the page on a server that names the key, the recovery keeps its own`() {
        val scores = listOf("READINESS", "SLEEP_SCORE", "HEALTH_SCORE", "STRESS_SCORE", "STRAIN_SCORE", "RECOVERY_SCORE")
        assertTrue(scores.none { ScoreTimelineModel.serves(it, contract = false) })
        assertEquals(scores.dropLast(1), scores.filter { ScoreTimelineModel.serves(it, contract = true) })
    }

    @Test
    fun `the picker steps through the stored days and stops at both ends`() {
        val newest = page(ScoreTimelineModel.DayAnswer.Loading)
        assertEquals(29, newest.days.size)
        assertFalse(newest.canGoNext)
        assertEquals("2026-11-28", newest.previousDay)
        val oldest = page(ScoreTimelineModel.DayAnswer.Loading, "2026-11-01")
        assertFalse(oldest.canGoPrevious)
        assertEquals("2026-11-02", oldest.nextDay)
    }

    @Test
    fun `while a day is on its way its stored number stands alone, and a day without a page says so`() {
        val loading = page(ScoreTimelineModel.DayAnswer.Loading, "2026-11-20")
        assertTrue(loading.factors.isEmpty())
        assertNull(loading.factorsNote)
        assertEquals(70.0, loading.score)
        assertEquals(HLScoreRingTone.Neutral, loading.tone)
        assertEquals(localized("insights.scoreDetail.noFactors"), page(ScoreTimelineModel.DayAnswer.Missing, "2026-11-20").factorsNote)
        assertNull("stress has no parts to miss", page(ScoreTimelineModel.DayAnswer.Missing, metric = "STRESS_SCORE").factorsNote)
    }

    @Test
    fun `the page of a day fills the ring, the lines and the parts`() {
        val page = page(loaded())
        assertEquals(88.0, page.score)
        assertEquals(HLScoreRingTone.Band(HLScoreBand.good), page.tone)
        assertEquals(localized("insights.scoreDetail.coverage %lld %lld", 3, 5), page.coverage)
        assertEquals("30-day avg 80", page.mean)
        val (pulse, _, mood) = page.factors
        assertEquals("100" to HLScoreBand.good, pulse.valueText to pulse.band)
        assertEquals(localized("insights.scoreDetail.reading %@ %@", "54 bpm", "58"), pulse.meta)
        assertEquals(ScoreDetailModel.Target.Metric(MetricKind.restingHeartRate), pulse.target)
        assertEquals("45" to HLScoreBand.low, mood.valueText to mood.band)
        assertEquals(ScoreDetailModel.Target.Mood, mood.target)
        assertNull(mood.meta)
    }

    private fun reading(value: Double, unit: String, key: String = "x", metric: String = "READINESS", usual: Double? = null) =
        ScoreTimelineModel.readingLine(metric, key, ScoreDetail.Observed(value = value, unit = unit), usual)

    /** The account says how a clock is written, not the language of the phone. */
    @Test
    fun `a clock follows the hours the person chose`() {
        UserDefaults.standard.set("H24", forKey = HLTimeFormat.defaultsKey)
        assertEquals("23:15", ScoreTimelineModel.value(1395.0, "clock"))
        UserDefaults.standard.set("H12", forKey = HLTimeFormat.defaultsKey)
        assertEquals("11:15 PM", ScoreTimelineModel.value(1395.0, "clock").replace('\u202F', ' '))
    }

    @Test
    fun `a reading stands in its unit, and a threshold keeps its decimal`() {
        assertEquals("54 bpm", reading(54.0, "bpm"))
        assertEquals("14.2/min", reading(14.2, "breaths/min"))
        assertEquals("94%", reading(94.0, "%"))
        assertEquals(localized("insights.scoreDetail.spreadMinutes %@", "74"), reading(74.0, "sd-min"))
        assertEquals(localized("insights.scoreDetail.sleepScoreValue %@", "79"), reading(79.0, "score", "sleep"))
        assertEquals(listOf("HbA1c 5.7%", "HbA1c 6.0%"), listOf(5.7, 6.0).map { reading(it, "%", "GLYCAEMIA", "HEALTH_SCORE") })
        assertEquals(localized("insights.scoreDetail.stepsPerDay %@", "8,432"), reading(8432.0, "steps/day", "ACTIVITY", "HEALTH_SCORE"))
        assertNull(ScoreTimelineModel.readingLine("READINESS", "rhr", observed = null, usual = 58.0))
    }

    @Test
    fun `the row leads where the server says, else where the app knows, the mood only where it has a page`() {
        fun target(key: String, route: String?, fallback: MetricKind? = null, mood: Boolean = true) = ScoreTimelineModel.target(key, route, fallback, canOpenMood = mood)
        assertEquals(ScoreDetailModel.Target.Metric(MetricKind.hrv), target("hrv", "/metrics/HEART_RATE_VARIABILITY"))
        assertEquals(ScoreDetailModel.Target.Metric(MetricKind.restingHeartRate), target("rhr", null, MetricKind.restingHeartRate))
        assertNull(target("timing", null))
        assertNull(target("mood", null, mood = false))
    }

    @Test
    fun `seven days are the last ones, or those that end with the picked day`() {
        val page = page(ScoreTimelineModel.DayAnswer.Loading)
        assertEquals(29, page.visibleBars(ScoreTimelineModel.Window.month).size)
        assertEquals(page.bars.takeLast(7), page.visibleBars(ScoreTimelineModel.Window.week))
        val early = page(ScoreTimelineModel.DayAnswer.Loading, "2026-11-10").visibleBars(ScoreTimelineModel.Window.week)
        assertEquals(7 to "2026-11-10", early.size to early.last().day)
    }

    @Test
    fun `only today and the 29 days before it have a page`() {
        val page = page(ScoreTimelineModel.DayAnswer.Loading)
        assertEquals(listOf(true, true, false, false), listOf("2026-11-29", "2026-10-31", "2026-10-30", "2026-11-30").map { page.isInWindow(it) })
    }

    @Test
    fun `the calculation is the method of the server`() {
        val method = page(loaded()).method
        assertEquals(listOf(localized("insights.scoreDetail.method.computed")), method.origin.map { it.title })
        assertEquals(
            listOf(localized("insights.scoreDetail.window.lastNightAgainst %lld", 30), localized("insights.scoreDetail.window.days %lld", 7), localized("insights.scoreDetail.window.lastNight")),
            method.inputs.take(3).map { it.detail },
        )
        assertEquals("25%", method.inputs.first().value)
        assertEquals("with one share unknown no rest is named", 3, method.inputs.size)
        assertEquals(localized("insights.scoreDetail.method.range %@ %@", "70", "100"), method.criteria.first().title)
        assertEquals(localized("insights.scoreDetail.coverage %lld %lld", 2, 5), method.criteria.last().value)
        assertEquals("https://healthlog.dev/scores", method.standard.single().link)
    }

    @Test
    fun `the parts of the health score keep the band of their report, and a withheld one is named`() {
        val pillars = """[{"key":"BLOOD_PRESSURE","value":84,"weight":0.5,"observed":{"value":128,"unit":"mmHg","asOf":"2026-11-29","label":"128/82 mmHg"},"usual":null,"valuesRoute":null},
            {"key":"ACTIVITY","value":91,"weight":0.5,"observed":null,"usual":null,"valuesRoute":null}]"""
        val page = page(loaded(detail("HEALTH_SCORE", withheld = """["WELLBEING"]""", components = pillars)), metric = "HEALTH_SCORE", bands = mapOf("ACTIVITY" to "red"))
        assertEquals("128/82 mmHg", page.factors[0].meta)
        assertEquals(ScoreDetailModel.Target.Metric(MetricKind.bloodPressure), page.factors[0].target)
        assertEquals(listOf(HLScoreBand.good, HLScoreBand.low), page.factors.map { it.band })
        assertTrue(page.withheld)
    }

    @Test
    fun `the legend of a load reads the other way`() {
        val rows = page(loaded(detail("STRESS_SCORE", components = "[]")), metric = "STRESS_SCORE").method.criteria
        val score = page(loaded()).method.criteria
        assertTrue(rows.first().value != score.first().value)
    }
}
