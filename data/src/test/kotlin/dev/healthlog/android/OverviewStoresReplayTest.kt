package dev.healthlog.android

import dev.healthlog.android.models.CoachDefaultWindow
import dev.healthlog.android.models.CoachReasoningLevel
import dev.healthlog.android.models.DashboardWidgetConfig
import dev.healthlog.android.models.DashboardWidgetLayout
import dev.healthlog.android.models.EmptyReason
import dev.healthlog.android.models.HeroRingID
import dev.healthlog.android.models.InsightsPrivacyMode
import dev.healthlog.android.models.Measurement
import dev.healthlog.android.models.MeasurementValue
import dev.healthlog.android.models.MetricDataState
import dev.healthlog.android.models.MetricKind
import dev.healthlog.android.models.MoodEntry
import dev.healthlog.android.models.ScoreRingID
import dev.healthlog.android.models.TimelineDay
import dev.healthlog.android.models.TimelineLaneKey
import dev.healthlog.android.repositories.AICoachSettingsRepository
import dev.healthlog.android.repositories.DashboardRepository
import dev.healthlog.android.repositories.MeasurementsRepository
import dev.healthlog.android.repositories.ReportSelectionRepository
import dev.healthlog.android.repositories.ServerCapabilitiesRepository
import dev.healthlog.android.repositories.TimelineRepository
import dev.healthlog.android.repositories.fetchCoachDefaultWindow
import dev.healthlog.android.repositories.setCoachDefaultWindow
import dev.healthlog.android.screens.dashboard.DashboardEmptyTilePolicy
import dev.healthlog.android.screens.dashboard.tiles.DashboardPulseTileSource
import dev.healthlog.android.screens.timeline.TimelineAxisStep
import dev.healthlog.android.screens.timeline.TimelineLaneTrack
import dev.healthlog.android.screens.timeline.TimelineMedicationGroup
import dev.healthlog.android.screens.timeline.TimelinePeriod
import dev.healthlog.android.screens.timeline.TimelineSummary
import dev.healthlog.android.services.pdf.ReportLocale
import dev.healthlog.android.stores.DashboardLayoutStore
import dev.healthlog.android.stores.DashboardStore
import dev.healthlog.android.stores.ReportSelectionStore
import dev.healthlog.android.stores.TimelinePreferences
import dev.healthlog.android.stores.TimelineStore
import dev.healthlog.android.stores.UnifiedSharingStore
import dev.healthlog.android.stores.commitStates
import dev.healthlog.android.stores.packageRequest
import dev.healthlog.android.stores.pdfArguments
import dev.healthlog.android.stores.prepareFHIRScope
import dev.healthlog.android.stores.refreshMetricStates
import dev.healthlog.android.stores.shareLinkBody
import dev.healthlog.android.stores.stateTag
import dev.healthlog.android.stores.synthesiseMissingTiles
import dev.healthlog.android.util.InMemoryUserDefaults
import dev.healthlog.android.util.addingTimeInterval
import dev.healthlog.android.util.iso8601
import dev.healthlog.android.util.swiftDescription
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The stores of the start page, the timeline and the page that shares, step by step as in `tools/overview/Sources/overview/Stores.swift`. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class OverviewStoresReplayTest : OverviewReplay() {
    @Test
    fun `the settings of the coach`() = overview("coach.settings") { w ->
        val repo = AICoachSettingsRepository(w.api)
        said("documents") { repo.fetchDocumentsAutoAiRead() }
        said("documentsOn") { repo.setDocumentsAutoAiRead(true) }
        said("privacy") { repo.fetchInsightsPrivacyMode() }
        said("privacyRaw") { repo.setInsightsPrivacyMode(InsightsPrivacyMode.raw) }
        said("disabled") { repo.fetchDisableCoach() }
        said("disable") { repo.setDisableCoach(true) }
        said("window") { repo.fetchCoachDefaultWindow() }
        said("token") { repo.currentCoachPrefsToken() }
        said("windowSet") { repo.setCoachDefaultWindow(CoachDefaultWindow.last30days) }
        said("reminders") {
            repo.setReminderSuggestionsEnabled(false)
            Unit
        }
        said("reasoning") { repo.setCoachReasoning(CoachReasoningLevel.medium) }
    }

    // MARK: - The layout of the start page

    private fun say(step: String, store: DashboardLayoutStore) = tellStep(
        step,
        store.layout.widgets.map { "${it.id} ${it.order} ${it.effectiveTileVisible} ${it.isRowPinned}" } + listOf(
            "pinned ${store.recentlyPinnedIds.sorted().joinToString(",")}", "error ${word(store.error)}", "today ${store.todayCardVisible}",
            "expanded ${store.tilesExpanded}",
            "kinds ${store.enabledHeroItemKinds.joinToString(",") { it.rawValue }} ${store.hasExplicitHeroItemKindSelection}",
            "rings ${store.selectedScoreRings.joinToString(",") { it.rawValue }} ${store.hasExplicitScoreRingSelection}",
            "order ${store.heroRingOrder.joinToString(",") { it.rawValue }}",
        ),
    )

    private fun repository(w: World) = DashboardRepository(w.api, heroItemKindsDeclared = { false }, featureKeys = { features })

    @Test
    fun `every change of the layout`() = overview("home.layout") { w ->
        val defaults = InMemoryUserDefaults()
        val store = DashboardLayoutStore(repository(w), defaults = defaults)
        say("before", store)
        store.load()
        say("loaded", store)
        tellStep("migrated", defaults.bool(forKey = DashboardLayoutStore.defaultsMigrationKey))
        store.load()
        store.toggleTileVisible(forId = "weight")
        say("hidden", store)
        tellStep("pin", store.setPinned(forId = "sleep", pinned = true))
        tellStep("unpin", store.setPinned(forIds = listOf("pulse", "restingHeartRate"), pinned = false))
        say("unpinned", store)
        store.reorder(listOf("bp", "weight", "nobody"))
        store.setScoreRings(selected = listOf(ScoreRingID.sleepScore, ScoreRingID.readiness), heroOrder = null)
        store.setScoreRings(
            selected = listOf(ScoreRingID.readiness, ScoreRingID.sleepScore),
            heroOrder = listOf(HeroRingID.healthScore, HeroRingID.readiness, HeroRingID.sleepScore),
        )
        store.setHeroRings(listOf(HeroRingID.sleepScore, HeroRingID.healthScore))
        store.setEnabledHeroItemKinds(emptyList())
        store.setTodayCardVisible(false)
        store.setTilesExpanded(true)
        store.setTilesExpanded(false)
        tellStep("rowPin", store.setRowPinned(forId = "weight", pinned = true))
        tellStep("rowPinNobody", store.setRowPinned(forId = "nobody", pinned = true))
        store.resetToDefaults()
        say("reset", store)
        store.clearOnLogout()
        say("gone", store)
    }

    @Test
    fun `a change of the layout the server refuses`() = overview("home.layout.refused") { w ->
        val store = DashboardLayoutStore(repository(w), defaults = InMemoryUserDefaults(mapOf(DashboardLayoutStore.defaultsMigrationKey to true)))
        store.load()
        tellStep("pin", store.setPinned(forId = "sleep", pinned = true))
        say("refused", store)
        store.setTilesExpanded(true)
        say("closed", store)
    }

    // MARK: - The tiles

    private fun say(step: String, store: DashboardStore) {
        val states = store.metricStates.map { (kind, state) ->
            val line = "${kind.rawValue} ${DashboardStore.stateTag(state)}"
            if (state is MetricDataState.Ready) "$line ${state.latest.id} ${state.latest.value.primaryComponent.swiftDescription()} ${state.samples.size}" else line
        }.sorted()
        val metrics = store.summary?.metrics.orEmpty()
        val tiles = metrics.map { "${it.id} ${it.latestValue?.swiftDescription() ?: "-"} [${it.sparkline.joinToString(", ") { value -> value.swiftDescription() }}]" }
        val hidden = metrics.filter {
            DashboardEmptyTilePolicy.shouldAutoHide(it, store.metricStates, fanOutSettledAt = store.fanOutSettledAt, now = noon.addingTimeInterval(2.0))
        }.map { it.id }
        tellStep(
            step,
            states + tiles +
                listOf("hidden ${hidden.joinToString(",")}", "settled ${store.fanOutSettledAt?.let(::iso8601) ?: "-"}", "error ${word(store.error)}"),
        )
    }

    @Test
    fun `where a tile gets its readings`() = overview("home.tiles") { w ->
        val store = DashboardStore(DashboardRepository(w.api))
        val readings = MeasurementsRepository(w.api)
        val layout = DashboardWidgetLayout(
            widgets = listOf("weight", "bp", "pulse", "hrv", "glucose", "steps").mapIndexed { order, id ->
                DashboardWidgetConfig(id = id, visible = true, tileVisible = id != "glucose", order = order)
            },
        )
        store.load()
        say("loaded", store)
        store.synthesiseMissingTiles(layout)
        say("places", store)
        val moods = listOf(0 to 5, 1 to 2, 2 to 4, 3 to 1, 3 to 3, 9 to 5).mapIndexed { index, (days, score) ->
            MoodEntry(id = "mood-$index", recordedAt = noon.addingTimeInterval(-days * 86_400.0), score = score)
        }
        val kinds = listOf(
            MetricKind.weight, MetricKind.bloodPressure, MetricKind.pulse, MetricKind.restingHeartRate, MetricKind.hrv, MetricKind.hrvRMSSD,
            MetricKind.steps, MetricKind.mood, MetricKind.bmi,
        )
        store.refreshMetricStates(kinds, measurementsRepo = readings, moodEntries = moods, now = noon)
        say("read", store)
        (store.metricStates[MetricKind.mood] as? MetricDataState.Ready)?.let { state ->
            tellStep("mood", state.samples.map { "${it.id} ${iso8601(it.recordedAt)} ${it.value.primaryComponent.swiftDescription()}" })
        }
        // What was ready stays ready.
        val steps = listOf(Measurement(id = "step-0", kind = MetricKind.steps, recordedAt = noon, value = MeasurementValue.Scalar(4000.0)))
        store.commitStates(mapOf(MetricKind.weight to MetricDataState.Empty(EmptyReason.NoData), MetricKind.steps to MetricDataState.Ready(steps.first(), steps)))
        say("again", store)
        val slots = DashboardPulseTileSource.slots(
            `for` = store.summary?.metrics.orEmpty(), digest = null, restingState = store.metricStates[MetricKind.restingHeartRate],
            pulseTileVisible = true, hrvMeasure = MetricKind.hrvRMSSD,
        )
        tellStep("slots", slots.map { "${it.layoutKind.rawValue} ${it.metric.id}" })
        store.clearOnLogout()
        say("gone", store)
    }

    // MARK: - The timeline

    private fun say(step: String, store: TimelineStore) {
        val phase = when (val phase = store.phase) {
            TimelineStore.Phase.Idle -> "idle"
            TimelineStore.Phase.Loading -> "loading"
            is TimelineStore.Phase.Loaded -> "loaded ${phase.read.lanes.size} ${phase.read.series.size}"
            TimelineStore.Phase.ModuleOff -> "moduleOff"
            TimelineStore.Phase.Refused -> "refused"
            TimelineStore.Phase.Failed -> "failed"
        }
        tellStep(
            step,
            listOf(
                phase, store.period.rawValue, "${TimelineDay.key(store.window.from)} ${TimelineDay.key(store.window.to)}",
                "day ${store.summaryDay?.let { TimelineDay.key(it) } ?: "-"}", "${store.isRefreshing}", store.values.joinToString(","),
                store.hiddenLanes.map { it.rawValue }.sorted().joinToString(","),
            ),
        )
    }

    private val today = checkNotNull(TimelineDay.number("2026-12-23"))

    private fun timelineStore(w: World): TimelineStore {
        val repository = TimelineRepository(w.api)
        return TimelineStore(TimelinePreferences(InMemoryUserDefaults()), todayProvider = { today }) { zoom, from, to, values ->
            repository.fetchTimeline(zoom = zoom, from = from, to = to, values = values)
        }
    }

    @Test
    fun `the timeline, its periods, its zoom and its rules`() = overview("timeline.store") { w ->
        val store = timelineStore(w)
        say("before", store)
        tellStep("off", store.load(moduleOn = false))
        tellStep("load", store.load(moduleOn = null))
        say("quarter", store)
        for (period in TimelinePeriod.allCases) {
            store.choose(period)
            say("choose.${period.rawValue}", store)
            store.load(moduleOn = true)
            say("read.${period.rawValue}", store)
        }
        store.choose(TimelinePeriod.quarter)
        store.zoom(from = store.window, scale = 2.0, anchor = 0.25)
        say("closer", store)
        store.zoom(from = store.window, scale = 0.01, anchor = 0.5)
        say("farther", store)
        store.zoom(from = store.window, scale = 1000.0, anchor = 1.5)
        say("closest", store)
        store.pan(from = store.window, days = -40)
        say("earlier", store)
        store.pan(from = store.window, days = 400)
        say("later", store)
        store.choose(TimelinePeriod.month)
        store.selectedDay = TimelineDay.number("2026-12-02")
        store.setValue("WEIGHT", shown = false)
        store.setValue("symptom:head", shown = true)
        store.setLane(TimelineLaneKey.documents, shown = false)
        store.setLane(TimelineLaneKey.visits, shown = false)
        store.setLane(TimelineLaneKey.visits, shown = true)
        store.load(moduleOn = true)
        say("chosen", store)
        tellStep("on", store.switchOn { true })
        val read = checkNotNull(store.read)
        for (day in listOf("2026-12-02", "2026-11-22", "2026-10-15", "2026-12-23")) {
            tellStep("summary.$day", TimelineSummary.make(read, day = checkNotNull(TimelineDay.number(day)), today = today, hidden = setOf(TimelineLaneKey.visits)))
        }
        for ((name, period) in listOf("year" to TimelinePeriod.year, "month" to TimelinePeriod.month)) {
            val window = period.window(today = today, dataFrom = null)
            tellStep(
                "tracks.$name",
                TimelineLaneTrack.tracks(read, window, today = today, hidden = setOf(TimelineLaneKey.allergies)) { "${it.kind.rawValue} ${it.label}" },
            )
            tellStep("days.$name", (window.monthStarts + window.yearStarts).map { TimelineDay.key(it) })
            for (width in listOf(0, 80, 200, 400, 800, 4000)) {
                val step = TimelineAxisStep.step(window, width = width.toDouble())
                tellStep("axis.$name.$width", listOf(step.name) + step.starts(`in` = window).map { TimelineDay.key(it) })
            }
        }
        tellStep(
            "doses",
            TimelineMedicationGroup.groups(read.items(of = TimelineLaneKey.medications)).map { group ->
                listOf(group.key, group.label) + listOf("2026-01-01", "2026-05-01", "2026-12-01").map { group.dose(on = it) ?: "-" } + group.strayDoses.map { it.id }
            },
        )
        val quarter = TimelinePeriod.quarter.window(today = today, dataFrom = null)
        tellStep("young", listOf(-10, -40, -400).map { TimelinePeriod.youngRecordWindow(quarter, dataFrom = today + it, today = today) })
        tellStep("fractions", listOf(0.0, 0.5, 0.999, 1.0, 2.0, -1.0).map { store.window.day(atFraction = it) } + store.window.span)
    }

    @Test
    fun `a timeline this account may not see`() = overview("timeline.refused") { w ->
        val store = timelineStore(w)
        tellStep("refused", store.load(moduleOn = true))
        say("state", store)
        tellStep("off", store.switchOn { false })
    }

    // MARK: - The page that shares

    private fun words(issues: List<UnifiedSharingStore.ExpiryIssue>): String = issues.joinToString(",") {
        when (it) {
            UnifiedSharingStore.ExpiryIssue.Missing -> "missing"
            UnifiedSharingStore.ExpiryIssue.NotInFuture -> "notInFuture"
            is UnifiedSharingStore.ExpiryIssue.TooFarAhead -> "tooFarAhead ${it.maxDays}"
        }
    }

    private fun say(step: String, store: UnifiedSharingStore) = tellStep(
        step,
        listOf(
            store.outputForm?.rawValue ?: "-", store.offeredLeaves.joinToString(","), store.currentSelection.leaves.joinToString(","),
            "dropped ${store.droppedForForm.joinToString(",")}", "${store.periodDays} ${store.includeCharts} ${store.needsSectionChoice}",
            store.expiresAt?.let(::iso8601) ?: "-", "expiry ${words(store.validateExpiry())}",
        ),
    )

    @Test
    fun `what each form is asked for with`() = overview("sharing.form") { w ->
        val profile = ReportSelectionStore(ServerCapabilitiesRepository(w.api), ReportSelectionRepository(w.api))
        val store = UnifiedSharingStore(profile, form = UnifiedSharingStore.OutputForm.link, now = { noon }, calendar = berlin)
        say("before", store)
        tellStep("linkBefore", store.shareLinkBody() == null)
        store.load()
        say("link", store)
        tellStep("linkWithoutLabel", store.shareLinkBody() == null)
        store.linkLabel = "  Dr. Example \n"
        tellStep("linkBody", store.shareLinkBody()?.let { listOf(it.label, it.rangeStart, it.rangeEnd ?: "-", it.expiresAt) + it.selection.leaves })
        store.linkLabel = "👩‍👩‍👧".repeat(120)
        tellStep("longest", store.shareLinkBody() == null)
        store.linkLabel += "x"
        tellStep("tooLong", store.shareLinkBody() == null)
        store.linkLabel = "Practice"
        val cap = berlin.dateByAddingDays(90, to = noon)
        for ((name, date) in listOf("past" to noon, "cap" to cap, "tooFar" to cap.plusSeconds(1))) {
            store.expiresAt = date
            tellStep("expiry.$name", listOf(words(store.validateExpiry()), "${store.shareLinkBody() == null}"))
        }
        store.expiresAt = null
        tellStep("expiry.none", words(store.validateExpiry()))
        store.periodDays = 365
        store.setOutputForm(UnifiedSharingStore.OutputForm.pdf)
        store.practiceName = "  "
        tellStep("pdf", store.pdfArguments(locale = "de")?.let { listOf("${it.days}", it.locale, it.practiceName ?: "-") + it.selection.leaves })
        store.practiceName = " Practice "
        tellStep("practice", store.pdfArguments(locale = "de")?.practiceName)
        tellStep("notZip", store.packageRequest() == null)
        store.setOutputForm(UnifiedSharingStore.OutputForm.zip)
        store.selectAll()
        say("all", store)
        store.includeCharts = false
        tellStep("zip", store.packageRequest()?.let { listOf("${it.range?.days ?: 0}", "${it.includeCharts ?: true}") + it.selection.leaves })
        store.clearSelection()
        tellStep("nothing", listOf("${store.packageRequest() == null}", "${store.isDocumentsOnly}", "${store.needsSectionChoice}"))
        store.toggle("WEIGHT")
        store.setOutputForm(UnifiedSharingStore.OutputForm.fhir)
        tellStep("fhir", store.prepareFHIRScope())
        say("after", store)
        store.setOutputForm(UnifiedSharingStore.OutputForm.link)
        store.save()
        say("saved", store)
        tellStep(
            "languages",
            ReportLocale.entries.map {
                val everything = it.exportServerCode(
                    serverAcceptsDutch = true, serverAcceptsKorean = true, serverAcceptsSpanish = true, serverAcceptsRussian = true, serverAcceptsChinese = true,
                )
                "${it.rawValue} ${it.exportServerCode(serverAcceptsDutch = false)} $everything"
            },
        )
    }
}
