package dev.healthlog.android.stores

import dev.healthlog.android.Answer
import dev.healthlog.android.TestServer
import dev.healthlog.android.World
import dev.healthlog.android.models.DailyDigest
import dev.healthlog.android.models.DailyPriorityItem
import dev.healthlog.android.models.DerivedMetricDTO
import dev.healthlog.android.models.SameTimeBaseline
import dev.healthlog.android.models.SameTimeBaselineGate
import dev.healthlog.android.models.SameTimeBaselineMetric
import dev.healthlog.android.models.SameTimeBaselineType
import dev.healthlog.android.models.sameTimeBaseline
import dev.healthlog.android.models.sameTimeBaselineGate
import dev.healthlog.android.repositories.DerivedMetricsRepository
import dev.healthlog.android.screens.insights.IntradayDays
import dev.healthlog.android.util.hlJson
import java.time.Instant
import java.time.ZoneId
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Today against the usual day at this hour: the answer, the reasons there is none yet, and what stands through a lost connection. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class SameTimeBaselineTests {
    @get:Rule
    val server = TestServer()
    private val repo by lazy { DerivedMetricsRepository(World(server).api) }
    private val store by lazy { DerivedInsightsStore(repo) }

    private val steps = "[0,0,0,0,0,120,900,2400,3800,5200]"
    private val usual = "[0,0,0,0,10,240,1100,2100,3300,4650.5]"

    private fun ok(
        type: String = "ACTIVITY_STEPS", hour: Int = 9, percent: String = "112", today: String = steps, typical: String = usual,
        low: Double = 3900.0, high: Double = 5400.0, day: String = "2026-07-31",
    ) = """{"metric":"SAME_TIME_BASELINE","status":"ok","value":{"type":"$type","unit":"count","timezone":"Europe/Berlin","dateKey":"$day","asOfHour":$hour,
        "todayValue":5200,"typicalValue":4650.5,"typicalLow":$low,"typicalHigh":$high,"delta":549.5,"percentOfTypical":$percent,"band":"above",
        "todayCurve":$today,"typicalCurve":$typical,"baselineDays":21,"windowDays":28},
        "coverage":{"requiredInputs":1,"presentInputs":1,"historyDays":21,"missing":[]},"confidence":{"score":82,"band":"high"},
        "provenance":{"inputs":["ACTIVITY_STEPS"],"source":"live","windowDays":28,"computedAt":"2026-07-31T10:00:00+02:00"},"reason":null,"assessment":null}"""

    private fun gated(reason: String, days: Int = 0, missing: String = "[]") =
        """{"metric":"SAME_TIME_BASELINE","status":"insufficient","value":null,"coverage":{"requiredInputs":1,"presentInputs":0,"historyDays":$days,"missing":$missing},
            "confidence":null,"provenance":{"inputs":[],"source":"none","windowDays":28,"computedAt":"2026-07-31T10:00:00+02:00"},"reason":"$reason","assessment":null}"""

    private fun read(json: String, type: SameTimeBaselineType = SameTimeBaselineType.default): DerivedMetricDTO? {
        server.answer = { Answer.data(json) }
        return runBlocking { repo.fetchSameTimeBaseline(type) }
    }

    private fun baseline(json: String): SameTimeBaseline = checkNotNull(read(json)?.sameTimeBaseline)

    @Test
    fun `every field of an answer is read, and nothing is rounded again`() {
        val answer = checkNotNull(read(ok()))
        assertTrue(answer.isOK)
        assertNull(answer.sameTimeBaselineGate)
        assertEquals(
            SameTimeBaseline(
                type = SameTimeBaselineType.activitySteps, unit = "count", timezone = "Europe/Berlin", dateKey = "2026-07-31", asOfHour = 9,
                todayValue = 5200.0, typicalValue = 4650.5, typicalLow = 3900.0, typicalHigh = 5400.0, delta = 549.5, percentOfTypical = 112,
                band = SameTimeBaseline.Band.above, todayCurve = listOf(0.0, 0.0, 0.0, 0.0, 0.0, 120.0, 900.0, 2400.0, 3800.0, 5200.0),
                typicalCurve = listOf(0.0, 0.0, 0.0, 0.0, 10.0, 240.0, 1100.0, 2100.0, 3300.0, 4650.5), baselineDays = 21, windowDays = 28,
            ),
            answer.sameTimeBaseline,
        )
        assertTrue("a count is no unit to show", "count" !in checkNotNull(answer.sameTimeBaseline).displayUnit)
    }

    @Test
    fun `one measurement is asked for by its type`() {
        read(ok("FLIGHTS_CLIMBED"), SameTimeBaselineType.flightsClimbed)
        val url = server.requests.single().url
        assertEquals("/api/insights/derived", url.encodedPath)
        assertEquals("SAME_TIME_BASELINE" to "FLIGHTS_CLIMBED", url.queryParameter("metric") to url.queryParameter("type"))
    }

    @Test
    fun `both curves have a point for every hour that is over, 23 at most`() {
        val nine = baseline(ok())
        assertTrue(nine.curvesAreAligned)
        assertEquals((0..9).toList(), nine.curvePoints.map { it.hour })
        assertEquals(5200.0 to 4650.5, nine.curvePoints.last().let { it.today to it.typical })
        val curve = (0..22).joinToString(",", "[", "]") { "${it * 400}" }
        assertEquals(23, baseline(ok(hour = 22, today = curve, typical = curve)).curvePoints.size)
    }

    @Test
    fun `curves that do not fit the hour drop the chart and keep the numbers`() {
        val answer = baseline(ok(today = "[0,100,200]", typical = "[0,90,180]"))
        assertFalse(answer.curvesAreAligned)
        assertTrue(answer.curvePoints.isEmpty())
        assertEquals(5200.0 to SameTimeBaseline.Band.above, answer.todayValue to answer.band)
    }

    @Test
    fun `without a usual total at this hour there is no percentage, and all else stands`() {
        val answer = checkNotNull(read(ok(hour = 4, percent = "null", today = "[0,0,0,0,80]", typical = "[0,0,0,0,0]")))
        assertNull(answer.sameTimeBaselineGate)
        val baseline = checkNotNull(answer.sameTimeBaseline)
        assertNull(baseline.percentOfTypical)
        assertEquals(549.5 to 5, baseline.delta to baseline.curvePoints.size)
    }

    @Test
    fun `a band that was not formed lies on the usual value`() {
        val answer = baseline(ok(low = 4650.5, high = 4650.5))
        assertEquals(listOf(answer.typicalValue, answer.typicalValue), listOf(answer.typicalLow, answer.typicalHigh))
    }

    @Test
    fun `the days it has learned from come with the reason`() {
        for (days in listOf(0, 3, 13)) {
            val answer = checkNotNull(read(gated("learning_usual_day", days)))
            assertFalse(answer.isOK)
            assertNull(answer.sameTimeBaseline)
            assertEquals(SameTimeBaselineGate.LearningUsualDay(days), answer.sameTimeBaselineGate)
        }
        assertEquals(14, SameTimeBaselineMetric.requiredHistoryDays)
    }

    @Test
    fun `every other reason is a quiet state, also one this app does not know`() {
        val reasons = mapOf(
            "no_intraday_today" to SameTimeBaselineGate.NoIntradayToday, "day_too_young" to SameTimeBaselineGate.DayTooYoung,
            "unsupported_baseline_type" to SameTimeBaselineGate.UnsupportedType, "not_implemented" to SameTimeBaselineGate.NotImplemented,
            "some_future_reason" to SameTimeBaselineGate.Unknown("some_future_reason"),
        )
        for ((reason, gate) in reasons) {
            val answer = checkNotNull(read(gated(reason, missing = """["ACTIVITY_STEPS"]""")))
            assertEquals(gate, answer.sameTimeBaselineGate)
            assertEquals(reason, answer.sameTimeBaselineGate?.reason)
            assertNull(answer.sameTimeBaseline)
            assertEquals(listOf("ACTIVITY_STEPS"), answer.coverage.missing)
        }
    }

    @Test
    fun `a server without the route shows nothing`() {
        for (answer in listOf(Answer(404), Answer(422, """{"data":null,"error":"unsupported"}"""))) {
            server.answer = { answer }
            assertNull(runBlocking { repo.fetchSameTimeBaseline() })
        }
    }

    @Test
    fun `in the batch the type stands behind a colon, and the answer has the same name`() {
        val token = SameTimeBaselineType.activitySteps.batchToken
        assertEquals("SAME_TIME_BASELINE:ACTIVITY_STEPS", token)
        server.answer = { Answer.data("""{"metrics":{"$token":${ok()}}}""") }
        val answers = runBlocking { repo.fetchBatch(listOf(token)) }
        assertEquals(token, server.requests.single().url.queryParameter("metrics"))
        assertEquals(listOf(SameTimeBaselineType.activitySteps), answers.map { it.sameTimeBaseline?.type })
    }

    @Test
    fun `four measurements add up over a day`() {
        assertEquals(listOf("ACTIVITY_STEPS", "ACTIVE_ENERGY_BURNED", "WALKING_RUNNING_DISTANCE", "FLIGHTS_CLIMBED"), SameTimeBaselineType.entries.map { it.rawValue })
        assertEquals(SameTimeBaselineType.activitySteps, SameTimeBaselineType.default)
        assertFalse("it is read by type and never with the overview", SameTimeBaselineMetric.id in DerivedInsightsStore.surfacedMetrics)
    }

    @Test
    fun `the row of the start page is waved away for the day, and without a key not at all`() {
        fun row(key: String) = hlJson.decodeFromString<DailyDigest>(
            """{"date":"2026-07-31","score":null,"worthALook":[{"kind":"same_time_baseline",$key"title":"More on the move than usual at this time","body":"x","status":"info",
                "actions":[{"labelKey":"daily.action.viewSteps","intent":"steps.view","href":"/insights/steps"}],"moduleKey":"insights"}]}""",
        ).worthALook.single()
        val item = row(""""itemKey":"same_time_baseline:2026-07-31:ACTIVITY_STEPS",""")
        assertEquals(DailyPriorityItem.Kind.sameTimeBaseline, item.kindToken)
        assertTrue(item.isDismissible)
        assertEquals("steps.view", item.actions.first().intent)
        assertEquals(baseline(ok()).railItemKey, item.itemKey)
        assertEquals("same_time_baseline:2026-01-05:FLIGHTS_CLIMBED", SameTimeBaseline.railItemKey("2026-01-05", SameTimeBaselineType.flightsClimbed))
        assertFalse(row("").isDismissible)
    }

    @Test
    fun `each measurement keeps its own answer, also a reason, until logout`() = runBlocking {
        server.answer = { Answer.data(gated("learning_usual_day", 6)) }
        assertTrue(store.loadSameTimeBaseline())
        assertEquals(SameTimeBaselineGate.LearningUsualDay(6), store.sameTimeBaselines[SameTimeBaselineType.activitySteps]?.sameTimeBaselineGate)
        store.loadSameTimeBaseline(SameTimeBaselineType.flightsClimbed)
        assertEquals(setOf(SameTimeBaselineType.activitySteps, SameTimeBaselineType.flightsClimbed), store.sameTimeBaselines.keys)
        store.clearOnLogout()
        assertTrue(store.sameTimeBaselines.isEmpty())
        store.loadSameTimeBaseline()
        assertEquals("asked every time", 3, server.asked.size)
    }

    @Test
    fun `a read without an answer stays open and leaves nothing behind`() = runBlocking {
        server.stop()
        assertFalse(store.loadSameTimeBaseline())
        assertTrue(store.sameTimeBaselines.isEmpty())
    }

    @Test
    fun `a lost connection keeps the numbers of today, a refusal clears them`() = runBlocking {
        val today = IntradayDays.dayKey(ZoneId.of("Europe/Berlin"))
        for ((status, kept) in listOf(503 to true, 422 to false)) {
            server.answer = { Answer.data(ok(day = today)) }
            assertTrue(store.loadSameTimeBaseline())
            assertNotNull(store.sameTimeBaselines[SameTimeBaselineType.activitySteps]?.sameTimeBaseline)
            server.answer = { if (status == 422) Answer(422, """{"data":null,"error":"refused"}""") else Answer(status) }
            store.loadSameTimeBaseline()
            assertEquals("$status", kept, SameTimeBaselineType.activitySteps in store.sameTimeBaselines)
        }
        server.answer = { Answer.data(ok(day = today)) }
        store.loadSameTimeBaseline()
        server.stop()
        assertFalse(store.loadSameTimeBaseline())
        assertTrue(SameTimeBaselineType.activitySteps in store.sameTimeBaselines)
    }

    @Test
    fun `numbers stand only on their own day, a reason always`() {
        val numbers = checkNotNull(read(ok()))
        val reason = checkNotNull(read(gated("learning_usual_day", 6)))
        val evening = Instant.parse("2026-07-31T21:30:00Z") // 23:30 in Berlin
        assertTrue(DerivedInsightsStore.isOfToday(numbers, evening))
        assertFalse(DerivedInsightsStore.isOfToday(numbers, evening.plusSeconds(3600)))
        assertTrue(DerivedInsightsStore.isOfToday(reason, evening.plusSeconds(3600)))
    }
}
