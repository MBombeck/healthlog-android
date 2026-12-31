package dev.healthlog.android.screens.insights

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.ComposeContentTestRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import dev.healthlog.android.designsystem.HLLayout
import dev.healthlog.android.designsystem.NavigationStack
import dev.healthlog.android.models.AIProvider
import dev.healthlog.android.models.MetricKind
import dev.healthlog.android.models.ServerFeatureKey
import dev.healthlog.android.screens.BloodPressureWorld
import dev.healthlog.android.screens.charts.ChartContextChoice
import dev.healthlog.android.screens.insights.sub.EcgDetailScreen
import dev.healthlog.android.screens.insights.sub.InsightsEcgPage
import dev.healthlog.android.screens.insights.sub.SleepHypnogramScreen
import dev.healthlog.android.screens.insights.sub.SleepHypnogramServices
import dev.healthlog.android.screens.insights.sub.SleepNightSource
import dev.healthlog.android.stores.AppContainer
import dev.healthlog.android.stores.ChartLabOverlayPreference
import dev.healthlog.android.stores.load
import dev.healthlog.android.testing.capture.CaptureVariant
import dev.healthlog.android.testing.capture.CapturedScreen
import dev.healthlog.android.testing.capture.ScreenCapture
import dev.healthlog.android.testing.capture.settle
import dev.healthlog.android.util.HLClock
import dev.healthlog.android.util.InMemoryUserDefaults
import dev.healthlog.android.util.localized
import java.time.Instant
import java.time.LocalDate
import java.util.concurrent.CountDownLatch
import kotlin.math.exp
import kotlin.math.sin
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The pages of the insights beside the blood pressure: the day of the pulse, the night, the recordings of the heart, and the week of readings. */
class InsightsPagesCapture(variant: CaptureVariant) : ScreenCapture(variant) {
    private lateinit var screen: CapturedScreen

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
        screen = capture(name, before = {
            show(shown)
            then()
        }) { content(container) }
    }

    private fun metric(
        name: String, kind: MetricKind, shown: String, world: BloodPressureWorld = world(), prepare: suspend (AppContainer) -> Unit = {}, then: ComposeContentTestRule.() -> Unit = {},
    ) = page(name, shown, world, prepare, then) { MetricPage(it, kind) }

    @Composable
    private fun MetricPage(container: AppContainer, kind: MetricKind) = InsightsMetricScreen(
        remember { InsightsMetricScreenState(kind, container.makeChartDetailStore(kind), InsightsMetricServices(container)) },
        InsightsMetricRoutes(openMeasurements = {}, openPage = {}, openReport = {}, openRecord = { {} }),
    )

    private fun shows(tag: String) = assertTrue("$tag in ${screen.elements.mapNotNull { it.id }}", screen.elements.any { it.id == tag })

    /** The middle of the text inside its button, against the middle of the button. */
    private fun isCentred(tag: String) {
        val button = screen.elements.first { it.id == tag }.frame
        // A line of Korean comes in pieces.
        val line = screen.texts.map { it.frame }.filter { it.y >= button.y - 1 && it.y + it.height <= button.y + button.height + 1 }
        assertEquals(tag, button.x + button.width / 2, (line.minOf { it.x } + line.maxOf { it.x + it.width }) / 2, 1.0)
    }

    private fun ComposeContentTestRule.show(tag: String) {
        // The answers come on the main thread, which only runs while the test lets it.
        waitUntil(20_000L) {
            waitForIdle()
            onAllNodes(hasTestTag(tag), useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()
        }
        settle()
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

    /** A page of its own over the metric, and back again. */
    @Test fun weekReadings() {
        val path = mutableStateListOf<Any>()
        page("insights-bp-week-readings", "bpWeek.readings", world { week(it, "get-completed-with-means") }, then = {
            onNodeWithTag("bpWeek.readings").performClick()
            show("bpWeek.readingsPage")
            assertEquals("a page, not a sheet", 1, path.size)
        }) { container -> NavigationStack(path, root = { MetricPage(container, MetricKind.bloodPressure) }, destination = {}) }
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
    @Test fun assessment() {
        assessed("insights-metric-pulse-assessment", "insights.metric.assessment.generated")
        val line = screen.elements.first { it.id == "insights.metric.assessment.generated" }.frame
        val words = screen.texts.first { it.frame.y >= line.y - 1 && it.frame.y + it.frame.height <= line.y + line.height + 1 }.frame
        assertTrue("the line ends at the margin of the page", line.x + line.width <= CaptureVariant.WIDTH - HLLayout.pageMargin.value + 0.5)
        assertTrue("the icon has its room beside the words", words.x + words.width + 8 <= line.x + line.width)
    }

    @Test fun assessmentFailed() = assessed("insights-metric-pulse-assessment-failed", "insights.metric.assessment.failed") { status["insights/pulse-status"] = 500 }

    private fun assessed(name: String, shown: String, world: BloodPressureWorld.() -> Unit = {}) = page(
        name, shown,
        world { path ->
            when (path) {
                "auth/me" -> """{"id":"user","ai":{"capabilities":{"statusText":{"available":true,"reason":null,"onDeviceAllowed":false}}}}"""
                "user/ai-provider" -> """{"provider":"OPENAI","aiAvailable":true}"""
                "insights/pulse-status" -> """{"hasProvider":true,"cached":true,"updatedAt":"2026-11-30T06:10:00.000Z","text":"Dein Puls liegt im Mittel bei 63 Schlägen pro Minute und schwankt wenig. In den letzten sieben Tagen war er etwas niedriger als davor."}"""
                else -> null
            }
        }.apply(world),
        prepare = {
            it.aiProviderStore.load()
            it.aiConsentStore.grant(`for` = AIProvider.openai)
        },
    ) { MetricPage(it, MetricKind.pulse) }

    @Test fun targetRange() {
        targets("insights-target-range")
        isCentred("target-editor.WEIGHT.save")
        isCentred("target-editor.reset")
    }

    /** An end the server would refuse: the window stands under the fields and nothing can be saved. */
    @Test fun targetOutOfBounds() {
        targets("insights-target-range-bounds") {
            onNodeWithTag("target-editor.WEIGHT.max").performTextReplacement("900")
            show("target-editor.WEIGHT.bounds")
        }
        assertFalse(screen.elements.first { it.id == "target-editor.WEIGHT.save" }.enabled)
    }

    private fun targets(name: String, then: ComposeContentTestRule.() -> Unit = {}) = metric(
        name, MetricKind.weight, "insights.metric.targetEdit.weight",
        world { path ->
            """{"targets":[{"type":"WEIGHT","label":"Gewicht","current":78.4,"average30":79.1,"trend":"down","unit":"kg","range":{"min":70,"max":80},"classification":{"category":"Im Zielbereich","color":"var(--success)"},"source":"x",
                "daysInRange7d":7,"daysLogged7d":7,"daysInRange30d":27,"daysLogged30d":30,"lastMetGoalAt":null,"streakDays":9,"insufficientData":false,"consistency7d":[]}],"pageSummary":{"targetsMetThisWeek":1,"totalTargets":1}}"""
                .takeIf { path == "insights/targets" }
                ?: """{"effective":{"WEIGHT":{"range":{"greenMin":70,"greenMax":80},"default":{"greenMin":62,"greenMax":81}}},"overrides":{"WEIGHT":{"min":70,"max":80}}}""".takeIf { path == "user/thresholds" }
        },
    ) {
        onNodeWithTag("insights.metric.targetEdit.weight").performClick()
        show("target-editor.WEIGHT.save")
        then()
    }

    // MARK: - The chart and what stands under it

    /** The days of the watch's own notices, on a page the server has no mark for. */
    @Test fun notices() {
        metric("insights-metric-bloodPressure-notices", MetricKind.bloodPressure, "chart.context.rail", noticed()) {
            onNodeWithTag("chart.context.mark").performTouchInput { click() }
            show("chart.context.detail")
            show("insights.metric.advanced")
        }
        assertEquals("the irregular rhythm is no matter of the pressure", 1, screen.elements.count { it.id == "chart.context.mark" })
        assertTrue("what the watch says is not a measurement", screen.elements.first { it.id == "chart.context.rail" }.label == localized("chartContext.listLabelWithNotices"))
    }

    /** The same marks stand in the chart alone. */
    @Test fun noticesFullscreen() = metric("insights-metric-bloodPressure-notices-fullscreen", MetricKind.bloodPressure, "chart.context.rail", noticed()) {
        show("insights.metric.advanced")
        onNodeWithTag("chart.card").performTouchInput { click(Offset(width * 0.5f, height * 0.1f)) }
        show("chartDetail.fullscreen.dismiss")
    }

    private fun noticed() = world { path ->
        when (path) {
            "insights/context" -> """{"today":"2026-11-30","medications":[],"illnesses":[],"cyclePhases":[]}"""
            "insights/rhythm-events" -> """{"hasEvents":true,"events":[{"id":"e1","type":"HYPERTENSION_EVENT","classification":"FIRED","occurredAt":"2026-11-18T07:12:00.000Z","source":"APPLE_HEALTH","deviceType":"Apple Watch"},
                {"id":"e2","type":"IRREGULAR_RHYTHM_NOTIFICATION","classification":"IRREGULAR","occurredAt":"2026-11-08T21:40:00.000Z","source":"APPLE_HEALTH","deviceType":null}]}"""
            else -> null
        }
    }

    /** The values of an hour ago, and a server that does not answer now: they stay, with their age over them and in what is read aloud. */
    @Test fun storedState() {
        page("insights-metric-bloodPressure-stored", "metric.storedState", stored, then = { waitForAnswer() }) { AfterAnHour(it) }
        val age = checkNotNull(screen.elements.first { it.id == "metric.storedState" }.label)
        assertTrue(age, screen.elements.any { it.value?.startsWith(age) == true })
    }

    /** The chart alone says it too. */
    @Test fun storedStateFullscreen() = page("insights-metric-bloodPressure-stored-fullscreen", "metric.storedState", stored, then = {
        waitForAnswer()
        show("insights.metric.advanced")
        onNodeWithTag("chart.card").performTouchInput { click(Offset(width * 0.5f, height * 0.1f)) }
        show("chartDetail.fullscreen.dismiss")
        waitUntil(20_000L) { onAllNodes(hasTestTag("metric.storedState")).fetchSemanticsNodes().size == 2 }
    }) { AfterAnHour(it) }

    private val stored = world()

    /** The refusal: until then the chart is one that loads. */
    private fun ComposeContentTestRule.waitForAnswer() {
        waitUntil(20_000L) {
            waitForIdle()
            onAllNodes(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, localized("Loading"))).fetchSemanticsNodes().isEmpty()
        }
    }

    @Composable
    private fun AfterAnHour(container: AppContainer) {
        var isLater by remember { mutableStateOf(false) }
        LaunchedEffect(Unit) {
            val zone = HLClock.deviceZone()
            HLClock.hold(MOMENT.minusSeconds(3_600), zone)
            container.makeChartDetailStore(MetricKind.bloodPressure).load()
            HLClock.hold(MOMENT, zone)
            for (path in listOf("measurements/series", "measurements")) stored.status[path] = 503
            isLater = true
        }
        if (isLater) MetricPage(container, MetricKind.bloodPressure)
    }

    /** The ribbon of the cycle at the floor of the plot, and what its colours say. */
    @Test fun cycle() = metric(
        "insights-metric-bloodPressure-cycle", MetricKind.bloodPressure, "chart.context.cycle",
        world { path ->
            """{"today":"2026-11-30","medications":[],"illnesses":[],"cyclePhases":[{"phase":"LUTEAL","start":"2026-10-25","end":"2026-11-06"},{"phase":"MENSTRUAL","start":"2026-11-07","end":"2026-11-11"},
                {"phase":"FOLLICULAR","start":"2026-11-12","end":"2026-11-19"},{"phase":"OVULATORY","start":"2026-11-20","end":"2026-11-22"},{"phase":"LUTEAL","start":"2026-11-23","end":"2026-11-30"}]}""".takeIf { path == "insights/context" }
        },
    ) {
        // The choice outlives a page, so it may still stand from the run before.
        ChartContextChoice.set(false)
        waitForIdle()
        // The periods may float over it.
        onNodeWithTag("chart.context.cycle").performSemanticsAction(SemanticsActions.OnClick)
        show("chart.context.cycleLegend")
        show("insights.metric.advanced")
    }

    /** The averages by time of day come with a request of their own. */
    @Test fun timeOfDayLoading() = metric(
        "insights-bp-time-of-day-loading", MetricKind.bloodPressure, "insights.bpTimeOfDay.loading", world { path -> if (path == "measurements/blood-pressure/time-of-day") never() else null },
    )

    // MARK: - A lab value over the same days

    private val marker = "lab:bm_ldl"

    private fun labs(name: String, shown: String, answer: () -> String? = { LABS }, chosen: Boolean = true, world: BloodPressureWorld.() -> Unit = {}, then: ComposeContentTestRule.() -> Unit = {}) = metric(
        name, MetricKind.weight, shown,
        world { path ->
            when (path) {
                "auth/me" -> """{"id":"user","modules":{"timeline":true},"ai":{"capabilities":{}}}"""
                "timeline" -> answer()
                else -> null
            }
        }.apply(world),
        prepare = { if (chosen) ChartLabOverlayPreference(it.defaults).setMarkerKey(marker, MetricKind.weight) },
        then = then,
    )

    /** One mark for each reading, the range as two edges, and the newest reading with its report under it. */
    @Test fun lab() {
        labs("insights-metric-lab", "insights.labOverlay.chart") {
            show("insights.labOverlay.excluded")
            lift()
        }
        shows("insights.labOverlay.chart")
        shows("insights.labOverlay.report")
    }

    @Test fun labEmpty() = labs("insights-metric-lab-empty", "insights.labOverlay.empty", { LABS.replace(Regex(""""points":\[[\s\S]*?]"""), """"points":[]""").replace(""""excluded":2""", """"excluded":0""") })

    @Test fun labLoading() = labs("insights-metric-lab-loading", "insights.labOverlay.loading", ::never)

    @Test fun labFailed() = labs("insights-metric-lab-failed", "insights.labOverlay.retry", world = { status["timeline"] = 500 }) { lift() }

    /** Out from under the periods, which float over the foot of the page. */
    private fun ComposeContentTestRule.lift() {
        onAllNodes(hasScrollToNodeAction() or hasScrollAction())[0].performTouchInput { swipe(center, center - Offset(0f, height * 0.25f), 400) }
        waitForIdle()
    }

    private fun ComposeContentTestRule.openAdvanced(shown: String) {
        onNodeWithTag("insights.metric.advanced").performTouchInput { click() }
        show(shown)
        lift()
    }

    /** The choice by panel, one without a panel last. */
    @Test fun labChoice() = labs("insights-metric-lab-choice", "insights.metric.advanced", chosen = false) {
        openAdvanced("insights.labOverlay.choice")
        onNodeWithTag("insights.labOverlay.choice").performClick()
        waitUntil(20_000L) { onAllNodes(hasText("LDL")).fetchSemanticsNodes().isNotEmpty() }
    }

    @Test fun labChoiceFailed() = labs("insights-metric-lab-choice-failed", "insights.metric.advanced", chosen = false, world = { status["timeline"] = 500 }) { openAdvanced("insights.labOverlay.choice.retry") }

    @Test fun labChoiceEmpty() = labs("insights-metric-lab-choice-none", "insights.metric.advanced", { """{"availableLabs":[],"labSeries":[]}""" }, chosen = false) {
        onNodeWithTag("insights.metric.advanced").performTouchInput { click() }
        waitUntil(20_000L) { onAllNodes(hasText(localized("insights.labOverlay.noMarkers"))).fetchSemanticsNodes().isNotEmpty() }
        settle()
        lift()
    }

    // MARK: - Scores of a maker and the two measures of the variability

    @Test fun deviceRecovery() = metric(
        "insights-metric-recovery", MetricKind.recoveryScore, "insights.deviceRecovery.whoop",
        world { path ->
            """{"measurements":[${(0 until 14).joinToString(",") { """{"id":"r$it","userId":"user","type":"RECOVERY_SCORE","value":${58 + it * 7 % 31},"unit":"score","source":"WHOOP","measuredAt":"${MOMENT.minusSeconds(it * 86_400L + 10_000)}","createdAt":"$MOMENT","updatedAt":"$MOMENT"}""" }}]}"""
                .takeIf { path == "measurements" }
        },
    )

    @Test fun otherMeasure() = metric(
        "insights-metric-hrv-other", MetricKind.hrvRMSSD, "insights.metric.hrv.otherMeasure",
        world { path -> """{"summaries":{"HEART_RATE_VARIABILITY":{"count":40,"latest":46,"avg30":45},"HRV_RMSSD":{"count":60,"latest":38,"avg30":37}},"recoveryEmpty":null,"hrvMeasure":"HRV_RMSSD"}""".takeIf { path == "analytics" } },
        prepare = { it.overview.recoveryInsightsStore.load() },
    )

    // MARK: - The day and the night

    /** Before the first answer the place is kept quietly. */
    @Test fun pulseLoading() = metric("insights-metric-pulse-day-loading", MetricKind.pulse, "insights.metric.pulse.intraday.loading", world { path -> if (path == "insights/pulse/intraday") never() else null })

    @Test fun rhythmLearning() = metric(
        "insights-metric-sleep-learning", MetricKind.sleep, "sleep.rhythm.learning",
        world { path ->
            """{"averagePerNight":{"state":"partial","averageMinutes":0,"nightsCounted":3,"nightsUntilReady":4},"sleepDebt":{"state":"partial","debtMinutes":0,"needMinutes":480,"nightsCounted":3,"nightsUntilReady":4,"windowNights":14}}"""
                .takeIf { path == "sleep/rhythm" }
        },
    ) { lift() }

    /** What else was measured, as two lines over the stages and as values for the night. */
    @Test fun nightOverlays() = nightPage("insights-sleep-night-overlays", "sleep.overlay.switches", NIGHT.dropLast(1) + ""","overlays":$OVERLAYS}""") {
        onNodeWithTag("sleep.overlay.pulse").performClick()
        onNodeWithTag("sleep.overlay.respiration").performClick()
        show("sleep.overlay.nightValues")
    }

    /** Totals of one device, the course of another, two devices that disagree, and a night slept in another zone. */
    @Test fun nightElsewhere() = nightPage("insights-sleep-night-elsewhere", "sleep.hypnogram.zone", elsewhere()) {
        waitUntil(20_000L) { onAllNodes(hasTestTag("sleep.hypnogram.timelineSource"), useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty() }
    }

    private fun elsewhere(): String {
        val segments = NIGHT.substringAfter(""""segments":""").removeSuffix("}}")
        return NIGHT.substringBefore(""""segments":""") + """"segments":[],"reconstructed":true,"timeZone":"Etc/GMT+5","sourceDiscrepancy":{"deltaMinutes":38,"sources":[{"source":"APPLE_HEALTH","deviceType":null,"asleepMinutes":441},{"source":"WITHINGS","deviceType":null,"asleepMinutes":403}]},
            "timeline":{"source":"WITHINGS","deviceType":null,"start":"2026-11-29T22:00:00Z","end":"2026-11-30T05:40:00Z","awakenings":1,"segments":$segments}}}"""
    }

    private fun nightPage(name: String, shown: String, night: String, then: ComposeContentTestRule.() -> Unit = {}) =
        page(name, shown, world { path -> """{"data":$night}""".takeIf { path == "sleep/night" } }, then = then) { container ->
            val nights = container.overview.sleepNightRepo
            SleepHypnogramScreen(null, remember { SleepHypnogramServices(SleepNightSource(nights), nights::rate, defaults = InMemoryUserDefaults()) }, container.settingsStore.unitPreferences, onBack = {})
        }

    /** A result to speak about with a doctor. */
    @Test fun recordingToDiscuss() = page(
        "insights-ecg-detail-inconclusive", "insights.ecg.detail.clinicianNote", world { path -> answer("insights/ecg/ecg-1") { null }?.replace("NOT_DETECTED", "INCONCLUSIVE").takeIf { path == "insights/ecg/ecg-2" } },
        prepare = { it.overview.ecgStore.load() },
    ) { EcgDetailScreen(it.overview.ecgStore.recordings[1], it.overview.ecgStore, onBack = {}) }

    /** The answer does not come while the page is looked at. */
    private fun never(): String? {
        CountDownLatch(1).await()
        return null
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
            "weight" -> series("weight", "kg") { 78.4 + sin(it / 5.0) }
            "recoveryScore" -> series("recoveryScore", "score") { 70 + 9 * sin(it / 2.0) }
            "hrvRMSSD" -> series("hrvRMSSD", "ms") { 38 + 5 * sin(it / 2.0) }
            "sleep" -> series("sleep", "h") { 7.1 + sin(it / 2.0) }
            else -> series(query("kind").orEmpty(), "bpm") { 63 + 5 * sin(it / 3.0) }
        }
        "analytics/range" -> if (query("type") == "PULSE") """{"delta":-1.2,"deltaPct":-1.9,"range":"30d","trend":"down","unit":"bpm","windowDays":30}""" else if (query("type") == "WEIGHT") """{"delta":-0.6,"deltaPct":-0.8,"range":"30d","trend":"down","unit":"kg","windowDays":30}""" else null
        "insights/pulse/intraday" -> query("date")?.takeIf { it != "2026-11-30" }?.let {
            """{"dateKey":"$it","timezone":"Europe/Berlin","bucketMinutes":10,"baseline":null,"baselineSource":"none","resolution":"tenMin","series":[],"tension":null}"""
        } ?: """{"dateKey":"2026-11-30","timezone":"Europe/Berlin","bucketMinutes":10,"baseline":58.5,"baselineSource":"resting","resolution":"tenMin","series":[${
            (0 until 64).filter { it !in 40..44 }.joinToString(",") { val mean = 55 + 14 * exp(-((it - 58) / 9.0) * ((it - 58) / 9.0)) + it % 3; """{"startMinute":${it * 10},"count":6,"mean":$mean,"min":${mean - 4},"max":${mean + 8}}""" }
        }],"tension":null}"""
        // The usual range of the world is one of the blood pressure.
        "insights/coach-read" -> """{"baseline":null}""".takeIf { query("metric")?.startsWith("BLOOD_PRESSURE") != true }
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

        const val LABS = """{"availableLabs":[{"key":"lab:bm_ldl","biomarkerId":"bm_ldl","name":"LDL","unit":"mg/dL","panel":"Lipide"},{"key":"lab:bm_hdl","biomarkerId":"bm_hdl","name":"HDL","unit":"mg/dL","panel":"Lipide"},
            {"key":"lab:bm_hba1c","biomarkerId":"bm_hba1c","name":"HbA1c","unit":"%","panel":"Diabetes"},{"key":"lab:bm_crp","biomarkerId":"bm_crp","name":"CRP","unit":"mg/L"}],
            "labSeries":[{"key":"lab:bm_ldl","biomarkerId":"bm_ldl","name":"LDL","unit":"mg/dL","panel":"Lipide","band":{"low":60,"high":116},"points":[
                {"id":"l1","date":"2026-11-04","value":131,"rangeStatus":"above","referenceLow":60,"referenceHigh":116},{"id":"l2","date":"2026-11-15","value":54,"rangeStatus":"below","referenceLow":60,"referenceHigh":116},
                {"id":"l3","date":"2026-11-15","value":98,"rangeStatus":"in-range","referenceLow":60,"referenceHigh":116},{"id":"l4","date":"2026-11-24","value":121,"rangeStatus":"above","referenceLow":60,"referenceHigh":116,"report":{"id":"doc1","title":"Blutbild November"}}],"excluded":2}]}"""

        private fun grid(value: (Int) -> Double) = (0 until 46).joinToString(",") { val at = value(it); """{"at":"${Instant.parse("2026-11-29T22:00:00Z").plusSeconds(it * 600L)}","value":$at,"min":${at - 2},"max":${at + 2}}""" }

        val OVERLAYS = """{"from":"2026-11-29T22:00:00Z","to":"2026-11-30T05:40:00Z","bucketMinutes":10,"metrics":[
            {"kind":"pulse","type":"HEART_RATE","unit":"bpm","source":"APPLE_HEALTH","points":[${grid { 54 + 5 * sin(it / 6.0) }}],"summary":{"min":47,"max":61,"avg":54}},
            {"kind":"respiration","type":"RESPIRATORY_RATE","unit":"breaths/min","source":"APPLE_HEALTH","points":[${grid { 14 + sin(it / 4.0) }}],"summary":{"min":13,"max":15,"avg":14}},
            {"kind":"hrv","type":"HRV_RMSSD","unit":"ms","source":"OURA","points":[],"nightValue":46},{"kind":"skinTemperature","type":"SKIN_TEMPERATURE_DEVIATION","unit":"°C","source":"OURA","points":[],"nightValue":0.2}]}"""

        val NIGHT = """{"night":"2026-11-30","naps":[],"main":{"night":"2026-11-30","source":"APPLE_HEALTH","start":"2026-11-29T22:00:00Z","end":"2026-11-30T05:40:00Z","asleepMinutes":441,"awakeMinutes":7,"awakenings":1,"inBedMinutes":460,
            "stages":{"IN_BED":12,"AWAKE":7,"CORE":273,"DEEP":76,"REM":92},"segments":[${
            listOf("IN_BED" to 12, "CORE" to 91, "DEEP" to 48, "CORE" to 66, "REM" to 45, "AWAKE" to 7, "CORE" to 90, "DEEP" to 28, "REM" to 47, "CORE" to 26).fold(Instant.parse("2026-11-29T22:00:00Z") to emptyList<String>()) { (start, all), (stage, minutes) ->
                val end = start.plusSeconds(minutes * 60L)
                end to all + """{"stage":"$stage","start":"$start","end":"$end","minutes":$minutes}"""
            }.second.joinToString(",")
        }]}}"""
    }
}
