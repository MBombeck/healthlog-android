package dev.healthlog.android.screens.insights

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.ComposeContentTestRule
import androidx.compose.ui.test.click
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTouchInput
import dev.healthlog.android.models.AIProvider
import dev.healthlog.android.models.MetricKind
import dev.healthlog.android.models.ServerFeatureKey
import dev.healthlog.android.screens.BloodPressureWorld
import dev.healthlog.android.screens.insights.sub.EcgDetailScreen
import dev.healthlog.android.screens.insights.sub.InsightsEcgPage
import dev.healthlog.android.screens.insights.sub.SleepHypnogramScreen
import dev.healthlog.android.screens.insights.sub.SleepHypnogramServices
import dev.healthlog.android.screens.insights.sub.SleepNightSource
import dev.healthlog.android.stores.AppContainer
import dev.healthlog.android.testing.capture.CaptureVariant
import dev.healthlog.android.testing.capture.ScreenCapture
import java.time.Instant
import java.time.LocalDate
import kotlin.math.exp
import kotlin.math.sin
import kotlinx.coroutines.runBlocking
import org.junit.Test

/** The pages of the insights beside the blood pressure: the day of the pulse, the night, the recordings of the heart, and the week of readings. */
class InsightsPagesCapture(variant: CaptureVariant) : ScreenCapture(variant) {
    private fun page(
        name: String,
        shown: String,
        world: BloodPressureWorld = world(),
        prepare: suspend (AppContainer) -> Unit = {},
        then: ComposeContentTestRule.() -> Unit = {},
        content: @Composable (AppContainer) -> Unit,
    ) {
        val container = world.container()
        runBlocking {
            container.moduleGate.load()
            prepare(container)
        }
        capture(name, before = {
            show(shown)
            then()
        }) { content(container) }
    }

    private fun metric(name: String, kind: MetricKind, shown: String, world: BloodPressureWorld = world(), then: ComposeContentTestRule.() -> Unit = {}) = page(name, shown, world, then = then) { container ->
        InsightsMetricScreen(
            remember { InsightsMetricScreenState(kind, container.makeChartDetailStore(kind), InsightsMetricServices(container)) },
            InsightsMetricRoutes(openMeasurements = {}, openPage = {}, openReport = {}),
        )
    }

    private fun ComposeContentTestRule.show(tag: String) {
        // The answers come on the main thread, which only runs while the test lets it.
        waitUntil(20_000L) {
            waitForIdle()
            onAllNodes(hasTestTag(tag), useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()
        }
        repeat(10) {
            Thread.sleep(30)
            waitForIdle()
        }
        runCatching { onAllNodes(hasTestTag(tag), useUnmergedTree = true)[0].performScrollTo() }
        waitForIdle()
    }

    @Test fun pulse() = metric("insights-metric-pulse", MetricKind.pulse, "insights.metric.pulse.intraday")

    @Test fun sleep() = metric("insights-metric-sleep", MetricKind.sleep, "insights.metric.sleep.hypnogram")

    @Test fun night() = page("insights-sleep-night", "sleep.night.rating") { container ->
        val nights = container.overview.sleepNightRepo
        SleepHypnogramScreen(null, remember { SleepHypnogramServices(SleepNightSource(nights), nights::rate) }, container.settingsStore.unitPreferences, onBack = {})
    }

    @Test fun noNight() = page("insights-sleep-night-empty", "sleep.hypnogram.empty", world { path -> if (path == "sleep/night") """{"data":{"night":null,"main":null,"naps":[]}}""" else null }) { container ->
        val nights = container.overview.sleepNightRepo
        SleepHypnogramScreen(null, remember { SleepHypnogramServices(SleepNightSource(nights), nights::rate) }, container.settingsStore.unitPreferences, onBack = {})
    }

    @Test fun recordings() = page("insights-ecg", "insights.ecg.list") { InsightsEcgPage(it.overview.ecgStore, open = {}, onBack = {}) }

    @Test fun noRecordings() = page("insights-ecg-empty", "insights.ecg.empty", world { path -> if (path == "insights/ecg") """{"recordings":[],"hasRecordings":false}""" else null }) {
        InsightsEcgPage(it.overview.ecgStore, open = {}, onBack = {})
    }

    @Test fun recording() = page("insights-ecg-detail", "insights.ecg.detail.waveform", prepare = { it.overview.ecgStore.load() }) {
        EcgDetailScreen(it.overview.ecgStore.recordings.first(), it.overview.ecgStore, onBack = {})
    }

    /** The way in stands under "Advanced" and opens the sheet with the first day. */
    @Test fun weekStarting() = metric("insights-bp-week-start", MetricKind.bloodPressure, "insights.metric.advanced") {
        onNodeWithTag("insights.metric.advanced").performTouchInput { click() }
        show("bpWeek.option.start")
        onNodeWithTag("bpWeek.option.start").performClick()
        show("bpWeek.startSheet")
    }

    @Test fun weekRunning() = metric("insights-bp-week-active", MetricKind.bloodPressure, "bpWeek.section", world { week(it, "get-active-one") })

    @Test fun weekOver() = metric("insights-bp-week-result", MetricKind.bloodPressure, "bpWeek.section", world { week(it, "get-completed-with-means") })

    /** Too few readings for a mean: the card says how many it takes. */
    @Test fun weekTooFew() = metric("insights-bp-week-too-few", MetricKind.bloodPressure, "bpWeek.result.tooFew", world { week(it, "get-completed-without-means") })

    @Test fun weekReadings() = metric("insights-bp-week-readings", MetricKind.bloodPressure, "bpWeek.readings", world { week(it, "get-completed-with-means") }) {
        onNodeWithTag("bpWeek.readings").performClick()
        show("bpWeek.readingsPage")
    }

    /** The day before had no reading. Today without one shows no card at all. */
    @Test fun noPulseThatDay() = metric("insights-metric-pulse-day-empty", MetricKind.pulse, "insights.metric.pulse.intraday") {
        onNodeWithTag("insights.metric.pulse.intraday.previous").performClick()
        show("insights.metric.pulse.intraday.empty")
    }

    /** Today beside what is usual at this hour. */
    @Test fun sameTime() = metric("insights-metric-steps", MetricKind.steps, "insights.sameTimeBaseline", world { path -> SAME_TIME.takeIf { path == "insights/derived" } })

    @Test fun sameTimeLearning() = metric("insights-metric-steps-learning", MetricKind.steps, "insights.sameTimeBaseline.gate", world { path -> LEARNING.takeIf { path == "insights/derived" } })

    /** A source with one total a day has no hour to compare at. */
    @Test fun sameTimeDaily() = metric("insights-metric-steps-daily", MetricKind.steps, "insights.sameTimeBaseline.daily.framing", world { path -> DAILY.takeIf { path == "insights/derived" } })

    /** The page of a notice lists the days it came. */
    @Test fun deviceNotice() = metric(
        "insights-metric-hypertension", MetricKind.hypertensionEvent, "insights.deviceEvents",
        world { path ->
            """{"hasEvents":true,"events":[{"id":"e1","type":"HYPERTENSION_EVENT","classification":"FIRED","occurredAt":"2026-11-28T07:12:00.000Z","source":"APPLE_HEALTH","deviceType":"Apple Watch"}]}"""
                .takeIf { path == "insights/rhythm-events" }
        },
    )

    /** The recording is there, its curve could not be read. */
    @Test fun recordingWithoutCurve() = page(
        "insights-ecg-detail-failed", "insights.ecg.detail.waveformFailed", world().apply { status["insights/ecg/ecg-1"] = 500 }, prepare = { it.overview.ecgStore.load() },
    ) { EcgDetailScreen(it.overview.ecgStore.recordings.first(), it.overview.ecgStore, onBack = {}) }

    /** The server's text about the metric, for an account with an AI that was agreed to on this phone. */
    @Test fun assessment() = page(
        "insights-metric-pulse-assessment", "insights.metric.assessment.generated",
        world { path ->
            when (path) {
                "auth/me" -> """{"id":"user","ai":{"capabilities":{"statusText":{"available":true,"reason":null,"onDeviceAllowed":false}}}}"""
                "user/ai-provider" -> """{"provider":"OPENAI","aiAvailable":true}"""
                "insights/pulse-status" -> """{"hasProvider":true,"cached":true,"updatedAt":"2026-11-30T06:10:00.000Z","text":"Dein Puls liegt im Mittel bei 63 Schlägen pro Minute und schwankt wenig. In den letzten sieben Tagen war er etwas niedriger als davor."}"""
                else -> null
            }
        },
        prepare = {
            it.aiProviderStore.load()
            it.aiConsentStore.grant(`for` = AIProvider.openai)
        },
    ) { container ->
        InsightsMetricScreen(
            remember { InsightsMetricScreenState(MetricKind.pulse, container.makeChartDetailStore(MetricKind.pulse), InsightsMetricServices(container)) },
            InsightsMetricRoutes(openMeasurements = {}, openPage = {}, openReport = {}),
        )
    }

    @Test fun targetRange() = metric(
        "insights-target-range", MetricKind.weight, "insights.metric.targetEdit.weight",
        world { path ->
            """{"targets":[{"type":"WEIGHT","label":"Gewicht","current":78.4,"average30":79.1,"trend":"down","unit":"kg","range":{"min":70,"max":80},"classification":{"category":"Im Zielbereich","color":"var(--success)"},"source":"x",
                "daysInRange7d":7,"daysLogged7d":7,"daysInRange30d":27,"daysLogged30d":30,"lastMetGoalAt":null,"streakDays":9,"insufficientData":false,"consistency7d":[]}],"pageSummary":{"targetsMetThisWeek":1,"totalTargets":1}}"""
                .takeIf { path == "insights/targets" }
                ?: """{"effective":{"WEIGHT":{"range":{"greenMin":70,"greenMax":80},"default":{"greenMin":62,"greenMax":81}}},"overrides":{"WEIGHT":{"min":70,"max":80}}}""".takeIf { path == "user/thresholds" }
        },
    ) {
        onNodeWithTag("insights.metric.targetEdit.weight").performClick()
        show("target-editor.WEIGHT.save")
    }

    private fun world(first: (String) -> String? = { null }) =
        BloodPressureWorld(features = listOf(ServerFeatureKey.bloodPressureWeek, ServerFeatureKey.sleepNightRating)) { path, query -> first(path) ?: answer(path, query) }

    /** The answers of the contract, moved so that its third day is the day of the captures. */
    private fun week(path: String, name: String): String? {
        if (path != "measurements/blood-pressure/home-week") return null
        val text = checkNotNull(javaClass.getResource("/bpweek/measurements-blood-pressure-home-week.$name.response.json")).readText()
        val moved = Regex("2027-01-\\d\\d").replace(text) { LocalDate.parse(it.value).minusDays(37).toString() }
        return moved.substringAfter("\"data\":").substringBeforeLast(",").trim()
    }

    private fun answer(path: String, query: (String) -> String?): String? = when (path) {
        "measurements/blood-pressure/home-week" -> """{"week":null}"""
        "measurements/series" -> when (query("kind")) {
            "bloodPressure" -> null
            "steps" -> series("steps", "steps") { 7_400 + 1_900 * sin(it / 2.0) }
            "sleep" -> series("sleep", "h") { 7.1 + sin(it / 2.0) }
            else -> series(query("kind").orEmpty(), "bpm") { 63 + 5 * sin(it / 3.0) }
        }
        "analytics/range" -> if (query("type") == "PULSE") """{"delta":-1.2,"deltaPct":-1.9,"range":"30d","trend":"down","unit":"bpm","windowDays":30}""" else null
        "insights/pulse/intraday" -> query("date")?.takeIf { it != "2026-11-30" }?.let {
            """{"dateKey":"$it","timezone":"Europe/Berlin","bucketMinutes":10,"baseline":null,"baselineSource":"none","resolution":"tenMin","series":[],"tension":null}"""
        } ?: """{"dateKey":"2026-11-30","timezone":"Europe/Berlin","bucketMinutes":10,"baseline":58.5,"baselineSource":"resting","resolution":"tenMin","series":[${
            (0 until 64).filter { it !in 40..44 }.joinToString(",") { val mean = 55 + 14 * exp(-((it - 58) / 9.0) * ((it - 58) / 9.0)) + it % 3; """{"startMinute":${it * 10},"count":6,"mean":$mean,"min":${mean - 4},"max":${mean + 8}}""" }
        }],"tension":null}"""
        "sleep/night" -> """{"data":$NIGHT}"""
        "sleep/rhythm" -> """{"averagePerNight":{"state":"ready","averageMinutes":431,"nightsCounted":14,"nightsUntilReady":0},"sleepDebt":{"state":"ready","debtMinutes":95,"needMinutes":480,"nightsCounted":14,"nightsUntilReady":0,"source":"OURA","windowNights":14},
            "chronotype":{"state":"ready","band":"intermediate","msfMinutes":225,"msfScMinutes":210.4,"socialJetlagMinutes":45,"freeNightsCounted":8,"freeNightsUntilReady":0,"workNightsCounted":20}}"""
        "insights/ecg" -> """{"hasRecordings":true,"recordings":[
            {"id":"ecg-1","recordedAt":"2026-11-28T07:12:33.000Z","averageHeartRate":61,"classification":"NOT_DETECTED","durationSeconds":30,"hasWaveform":true,"lead":"I","sampleCount":1500,"samplingFrequency":50,"source":"APPLE_HEALTH"},
            {"id":"ecg-2","recordedAt":"2026-11-12T19:40:00Z","averageHeartRate":88,"classification":"INCONCLUSIVE","durationSeconds":30,"hasWaveform":true,"lead":"I","sampleCount":1500,"samplingFrequency":50,"source":"APPLE_HEALTH"},
            {"id":"ecg-3","recordedAt":"2026-10-03T07:12:33Z","classification":"NOT_DETECTED","hasWaveform":false,"sampleCount":0}]}"""
        "insights/ecg/ecg-1" -> """{"averageHeartRate":61,"classification":"NOT_DETECTED","decimated":false,"durationSeconds":30,"lead":"I","recordedAt":"2026-11-28T07:12:33.000Z","samplingFrequency":50,"source":"APPLE_HEALTH","samples":[${
            (0 until 1500).joinToString(",") { "%.3f".format(java.util.Locale.ROOT, beat(it % 49 / 49.0)) }
        }]}"""
        else -> null
    }

    private fun series(kind: String, unit: String, value: (Int) -> Double): String {
        val points = (29 downTo 0).map { MOMENT.minusSeconds(it * 86_400L + 7_200) to value(it) }
        return """{"kind":"$kind","unit":"$unit","points":[${points.joinToString(",") { (at: Instant, value) -> """{"id":"p-$at","at":"$at","value":$value}""" }}],
            "stats":{"mean":${points.map { it.second }.average()},"min":${points.minOf { it.second }},"max":${points.maxOf { it.second }},"stdDev":1.1,"count":30},"referenceLines":[]}"""
    }

    /** One heart beat, [at] from 0 to 1. */
    private fun beat(at: Double): Double {
        fun wave(height: Double, center: Double, width: Double) = height * exp(-((at - center) / width) * ((at - center) / width))
        return wave(0.12, 0.18, 0.03) + wave(-0.12, 0.27, 0.012) + wave(1.1, 0.30, 0.014) + wave(-0.25, 0.335, 0.014) + wave(0.28, 0.55, 0.05)
    }

    private companion object {
        private fun derived(status: String, value: String, reason: String, days: Int) = """{"metric":"SAME_TIME_BASELINE","status":"$status","value":$value,"coverage":{"requiredInputs":1,"presentInputs":1,"historyDays":$days,"missing":[]},
            "confidence":null,"provenance":{"inputs":["ACTIVITY_STEPS"],"source":"HOUR","windowDays":28,"computedAt":"2026-11-30T09:30:00Z"},"reason":$reason}"""

        val SAME_TIME = derived(
            "ok",
            """{"type":"ACTIVITY_STEPS","mode":"hourly","unit":"count","timezone":"Europe/Berlin","dateKey":"2026-11-30","asOfHour":9,"todayValue":3120,"typicalValue":2480,"typicalLow":1900,"typicalHigh":2900,"delta":640,
                "percentOfTypical":126,"band":"above","todayCurve":[0,0,0,0,0,0,240,980,2200,3120],"typicalCurve":[0,0,0,0,0,20,180,760,1700,2480],"baselineDays":24,"windowDays":28}""",
            "null", 24,
        )
        val DAILY = derived(
            "ok",
            """{"type":"ACTIVITY_STEPS","mode":"daily_total","unit":"count","timezone":"Europe/Berlin","dateKey":"2026-11-30","todayValue":3120,"typicalValue":7400,"typicalLow":5900,"typicalHigh":8800,
                "percentOfTypical":42,"dayRangeReached":"not_yet","source":"WITHINGS","updatedAt":"2026-11-30T08:50:00.000Z","baselineDays":24,"windowDays":28}""",
            "null", 24,
        )
        val LEARNING = derived("insufficient", "null", "\"learning_usual_day\"", 5)

        val NIGHT = """{"night":"2026-11-30","naps":[],"main":{"night":"2026-11-30","source":"APPLE_HEALTH","start":"2026-11-29T22:00:00Z","end":"2026-11-30T05:40:00Z","asleepMinutes":441,"awakeMinutes":7,"awakenings":1,"inBedMinutes":460,
            "stages":{"IN_BED":12,"AWAKE":7,"CORE":273,"DEEP":76,"REM":92},"segments":[${
            listOf("IN_BED" to 12, "CORE" to 91, "DEEP" to 48, "CORE" to 66, "REM" to 45, "AWAKE" to 7, "CORE" to 90, "DEEP" to 28, "REM" to 47, "CORE" to 26).fold(Instant.parse("2026-11-29T22:00:00Z") to emptyList<String>()) { (start, all), (stage, minutes) ->
                val end = start.plusSeconds(minutes * 60L)
                end to all + """{"stage":"$stage","start":"$start","end":"$end","minutes":$minutes}"""
            }.second.joinToString(",")
        }]}}"""
    }
}
