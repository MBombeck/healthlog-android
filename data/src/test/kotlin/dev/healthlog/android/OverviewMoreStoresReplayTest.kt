package dev.healthlog.android

import dev.healthlog.android.models.CreateShareLinkBody
import dev.healthlog.android.models.DailyBriefingEmptyState
import dev.healthlog.android.models.DismissedHint
import dev.healthlog.android.models.HealthScorePillar
import dev.healthlog.android.models.MetricKind
import dev.healthlog.android.models.ReportSelection
import dev.healthlog.android.models.SeriesPoint
import dev.healthlog.android.models.TimeBucket
import dev.healthlog.android.repositories.AnalyticsRepository
import dev.healthlog.android.repositories.CoachConversationHistoryRepository
import dev.healthlog.android.repositories.CoachFactsRepository
import dev.healthlog.android.repositories.CorrelationsDiscoveryRepository
import dev.healthlog.android.repositories.DailyDigestRepository
import dev.healthlog.android.repositories.DashboardRepository
import dev.healthlog.android.repositories.DerivedMetricsRepository
import dev.healthlog.android.repositories.DismissedHintsRepository
import dev.healthlog.android.repositories.HealthScoreConfigRepository
import dev.healthlog.android.repositories.InsightsRepository
import dev.healthlog.android.repositories.PatternsRepository
import dev.healthlog.android.repositories.PersonalRecordsRepository
import dev.healthlog.android.repositories.ServerCapabilitiesRepository
import dev.healthlog.android.repositories.ShareLinkRepository
import dev.healthlog.android.services.personalrecords.StreakComputer
import dev.healthlog.android.stores.CoachConversationHistoryStore
import dev.healthlog.android.stores.CoachFactsStore
import dev.healthlog.android.stores.CorrelationsDiscoveryStore
import dev.healthlog.android.stores.DailyBriefingStore
import dev.healthlog.android.stores.DailyDigestStore
import dev.healthlog.android.stores.DerivedInsightsStore
import dev.healthlog.android.stores.DismissedHintsStore
import dev.healthlog.android.stores.HealthScoreConfigStore
import dev.healthlog.android.stores.HealthScoreStore
import dev.healthlog.android.stores.PersonalRecordsStore
import dev.healthlog.android.stores.ShareLinkStore
import dev.healthlog.android.stores.activeToDoHolds
import dev.healthlog.android.stores.dismissCompositionNotice
import dev.healthlog.android.stores.snoozeToDo
import dev.healthlog.android.util.InMemoryUserDefaults
import dev.healthlog.android.util.addingTimeInterval
import dev.healthlog.android.util.iso8601
import dev.healthlog.android.util.swiftDescription
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The stores that hold what the repositories read, step by step as in `tools/overview/Sources/overview/MoreStores.swift`. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class OverviewMoreStoresReplayTest : OverviewReplay() {
    /** What the stores with a clock take for now. */
    private var clock = noon

    private fun list(words: Iterable<String>) = words.joinToString(",")

    // MARK: - The start page

    private fun say(step: String, store: DailyDigestStore) = tellStep(
        step,
        listOf(
            when (store.presentation) {
                DailyDigestStore.Presentation.Loading -> "loading"
                is DailyDigestStore.Presentation.Data -> "data"
                is DailyDigestStore.Presentation.Morning -> "morning"
                DailyDigestStore.Presentation.Hidden -> "hidden"
                is DailyDigestStore.Presentation.Error -> "error"
            },
            "items ${list(store.digest?.worthALook.orEmpty().map { it.itemKey })}", "asks ${list(store.shownAsks.map { it.itemKey })}",
            "held ${list(store.heldAskKeys.sorted())}", "loaded ${store.hasLoadedOnce} ${store.isLoading} ${store.coachActionInFlight}",
            "error ${word(store.error)}", "later ${list(store.activeToDoHolds().keys.sorted())}",
        ),
    )

    @Test
    fun `what the start page says today`() = overview("home.digestStore") { w ->
        val defaults = InMemoryUserDefaults()
        val store = DailyDigestStore(DailyDigestRepository(w.api, featureKeys = { features }), defaults = defaults)
        store.profileTimeZoneProvider = { berlin.timeZone }
        store.now = { clock }
        store.morningOffered = { false }
        say("before", store)
        store.load()
        say("loaded", store)
        store.refreshIfStale()
        say("stillFresh", store)
        store.morningOffered = { true }
        clock = noon.addingTimeInterval(6 * 60.0)
        store.refreshIfStale()
        say("aged", store)
        tellStep("asks", store.shownAsks.map { it.itemKey })
        tellStep("notWritten", store.settleAsk(itemKey = "ask-1") { false })
        say("afterNo", store)
        tellStep("written", store.settleAsk(itemKey = "ask-1") { true })
        say("afterYes", store)
        tellStep("later", store.askLater(itemKey = "ask-2", dismissKey = "ask-2:later"))
        store.reloadIfAskWasOpened()
        store.noteAskOpened()
        store.reloadIfAskWasOpened()
        store.dismiss(itemKey = "milestone:30d")
        say("dismissed", store)
        store.coachCheckinKeep(planId = "plan-1")
        store.coachCheckinLetGo(planId = "plan-1")
        store.snoozeToDo(key = "dose", until = clock.addingTimeInterval(3600.0))
        store.snoozeToDo(key = "gone", until = clock.addingTimeInterval(-1.0))
        say("snoozed", store)
        tellStep("stored", DailyDigestStore.readHolds(defaults).keys.sorted())
        clock = noon.addingTimeInterval(86_400.0)
        store.refreshIfStale()
        say("nextDay", store)
        store.clearOnLogout()
        say("gone", store)
    }

    private fun say(step: String, store: DismissedHintsStore) = store.snapshot.let { held ->
        tellStep(step, listOf(held.server, held.dismiss, held.restore, held.localOnly, store.effectiveList).map(::list))
    }

    private fun hintsStore(w: World) =
        DismissedHintsStore(DismissedHintsRepository(w.api), userID = { "hermetic-user" }, isOpen = { true }, defaults = InMemoryUserDefaults())

    @Test
    fun `hints closed and brought back`() = overview("home.hintsStore") { w ->
        val store = hintsStore(w)
        say("before", store)
        store.refresh()
        say("read", store)
        store.dismiss(DismissedHint(DismissedHint.Family.labsChanges))
        say("closed", store)
        store.dismiss(checkNotNull(DismissedHint.of(DismissedHint.Family.correlationSeasonal, member = "STEPS")))
        say("member", store)
        tellStep(
            "isClosed",
            listOf(checkNotNull(DismissedHint.of(DismissedHint.Family.labsChanges, member = "x")), DismissedHint(DismissedHint.Family.aiSetup))
                .map { "${store.isDismissed(it)}" },
        )
        store.restore(DismissedHint(DismissedHint.Family.labsChanges))
        say("back", store)
        store.clearOnLogout()
        say("gone", store)
    }

    @Test
    fun `a hint the server does not take`() = overview("home.hintsStore.refused") { w ->
        val store = hintsStore(w)
        store.dismiss(DismissedHint(DismissedHint.Family.aiSetup))
        say("keptHere", store)
        store.restore(DismissedHint(DismissedHint.Family.aiSetup))
        say("back", store)
    }

    // MARK: - The health score

    @Test
    fun `the score, its parts, its course and its note`() = overview("home.scoreStore") { w ->
        val store = HealthScoreStore(AnalyticsRepository(w.api))
        val told = mutableListOf<String>()
        store.onScoreDidChange = { told += it?.score?.toString() ?: "none" }
        store.load()
        tellStep("score", listOf("${store.score?.score ?: -1}", "error ${word(store.error)}", "${store.isLoading}"))
        store.loadPillars()
        store.loadPillars()
        tellStep("pillars", store.pillarReport?.pillars?.map { "${it.id.rawValue} ${it.score?.swiftDescription() ?: "-"} ${it.reason ?: "-"}" })
        store.loadHistory()
        store.loadHistory()
        tellStep("history", store.history)
        tellStep("notice", store.score?.compositionNotice?.isShowable)
        tellStep("dismissed", store.dismissCompositionNotice())
        tellStep("noticeAfter", store.score?.compositionNotice?.isShowable)
        tellStep("again", store.dismissCompositionNotice())
        store.clearOnLogout()
        tellStep("told", told)
    }

    private fun say(step: String, store: HealthScoreConfigStore) = tellStep(
        step,
        listOf(
            "offered ${list(store.offeredPillars.map { it.rawValue })}", "chosen ${list(store.selection.map { it.rawValue }.sorted())}",
            "${store.hasChanges} ${store.loadFailed}",
            when (val outcome = store.outcome) {
                HealthScoreConfigStore.SaveOutcome.Idle -> "idle"
                HealthScoreConfigStore.SaveOutcome.Saved -> "saved"
                is HealthScoreConfigStore.SaveOutcome.Refused -> "refused ${outcome.reason.rawValue}"
                is HealthScoreConfigStore.SaveOutcome.Failed -> "failed"
            },
        ),
    )

    private suspend fun scoreConfigSteps(w: World) {
        val store = HealthScoreConfigStore(HealthScoreConfigRepository(w.api))
        say("before", store)
        store.load()
        say("loaded", store)
        store.toggle(HealthScorePillar.BloodPressure, isOn = true)
        store.toggle(HealthScorePillar.Sleep, isOn = false)
        say("changed", store)
        store.save()
        say("saved", store)
        store.clearOnLogout()
        say("gone", store)
    }

    @Test
    fun `the pillars a person chooses`() = overview("home.scoreConfigStore") { w -> scoreConfigSteps(w) }

    @Test
    fun `a choice that gives no score`() = overview("home.scoreConfigStore.refused") { w -> scoreConfigSteps(w) }

    // MARK: - Records

    @Test
    fun `records, their windows and the rows of days`() = overview("records.store") { w ->
        val store = PersonalRecordsStore(PersonalRecordsRepository(w.api), clock = { clock })
        store.load()
        tellStep(
            "records",
            store.enrichedRecords.map {
                "${it.id} ${it.bucket.rawValue} ${it.kind?.rawValue ?: "-"} ${it.previousValue?.swiftDescription() ?: "-"} " +
                    "${it.delta?.percent?.swiftDescription() ?: "-"} ${it.impressiveness.swiftDescription()}"
            },
        )
        tellStep("hero", store.heroRecord?.id)
        for (bucket in TimeBucket.entries) {
            store.selectedBucket = bucket
            tellStep("bucket.${bucket.rawValue}", store.visibleRecords.map { it.id })
        }
        tellStep("streaks", store.streakRecords.map { it.id })
        store.revalidateIfStale()
        // Days of a year with both changes of the clock, a gap, a day without steps and two readings on one day.
        val first = berlin.date(year = 2026, month = 3, day = 25)
        val totals = listOf(9000, 10_000, 12_000, 15_000, 11_000, 10_000, 9999, 0, 20_000, 20_000)
        val spring = totals.mapIndexed { index, value ->
            SeriesPoint(id = "p$index", at = berlin.dateByAddingDays(index, to = first).addingTimeInterval(12 * 3600.0), value = value.toDouble())
        } + SeriesPoint(id = "p6b", at = berlin.dateByAddingDays(6, to = first).addingTimeInterval(20 * 3600.0), value = 1.0)
        val october = berlin.date(year = 2026, month = 10, day = 24)
        val autumn = (0 until 3).map { SeriesPoint(id = "o$it", at = berlin.dateByAddingDays(it, to = october), value = 10_000.0) }
        val points = spring + autumn
        for ((name, some) in listOf("all" to points, "autumn" to autumn, "one" to points.take(2), "none" to emptyList())) {
            tellStep(
                "steps.$name",
                StreakComputer.derive(points = some, kind = MetricKind.steps, userId = "u", now = noon, calendar = berlin).map {
                    "${it.id} ${it.value.swiftDescription()} ${iso8601(it.achievedAt)} ${it.externalId ?: "-"} ${it.sourceMeasurementId ?: "-"}"
                },
            )
        }
        tellStep("noSteps", StreakComputer.derive(points = points, kind = MetricKind.weight, userId = "u", now = noon, calendar = berlin).size)
    }

    // MARK: - Links

    private fun say(step: String, store: ShareLinkStore) = tellStep(
        step,
        listOf(
            "links ${list(store.links.map { it.id })}", "active ${list(store.activeLinks.map { it.id })}", "retired ${list(store.retiredLinks.map { it.id })}",
            "fresh ${store.freshToken != null} ${store.freshPassphrase != null} ${store.freshShareUrl != null} ${store.freshQrUrl != null} " +
                "${store.freshProtected} ${store.freshLinkLabel ?: "-"}",
            "error ${store.error != null}", "again ${store.stepUp.isRequested}", "${store.isLoading} ${store.isCreating}",
            "leaves ${list(store.offeredLeaves)} ${store.leafVocabulary.size} ${store.hasSelectionVocabulary}",
        ),
    )

    private suspend fun linkSteps(w: World) {
        val store = ShareLinkStore(ShareLinkRepository(w.api), ServerCapabilitiesRepository(w.api))
        store.load()
        say("loaded", store)
        store.loadSelectionVocabulary()
        say("vocabulary", store)
        val body = CreateShareLinkBody(
            label = "Practice", rangeStart = "2026-09-24", rangeEnd = null, expiresAt = "2027-01-22T00:00:00.000Z",
            selection = ReportSelection(leaves = listOf("WEIGHT")),
        )
        tellStep("create", store.create(body))
        say("created", store)
        // The proof goes along once.
        store.stepUp.supply("proof-1")
        tellStep("createWithProof", store.create(body))
        tellStep("createWithoutProof", store.create(body))
        store.clearFreshToken()
        say("handedOn", store)
        store.revoke(id = "link-1")
        say("revoked", store)
        store.clearError()
        store.clearOnLogout()
        say("gone", store)
    }

    @Test
    fun `the links for a doctor`() = overview("sharing.links") { w -> linkSteps(w) }

    @Test
    fun `a link the server wants proof for`() = overview("sharing.links.refused") { w -> linkSteps(w) }

    // MARK: - The coach

    private fun say(step: String, store: CoachConversationHistoryStore) = tellStep(
        step,
        listOf(
            list(store.conversations.map { it.id }), "selected ${store.selected?.id ?: "-"}", "more ${store.canLoadMore}", "off ${store.isCoachDisabled}",
            "errors ${store.error != null} ${store.deleteError != null}", "${store.didLoad} ${store.isLoading} ${store.isLoadingDetail}",
        ),
    )

    private fun say(step: String, store: CoachFactsStore) = tellStep(
        step,
        listOf(
            list(store.groupedByCategory.map { (category, facts) -> "$category:${facts.joinToString("+") { it.id }}" }), "off ${store.isCoachDisabled}",
            "error ${store.error != null}", "${store.didLoad} ${store.isLoading}",
        ),
    )

    private suspend fun coachSteps(w: World) {
        val history = CoachConversationHistoryStore(CoachConversationHistoryRepository(w.api))
        history.load()
        say("history", history)
        history.loadMore()
        say("more", history)
        history.openConversation(id = "conversation-1")
        say("opened", history)
        history.deleteConversation(id = "conversation-1")
        say("deleted", history)
        history.deleteConversation(id = "nobody")
        history.clearDeleteError()
        history.clearError()
        history.clearOnLogout()
        say("gone", history)
        val facts = CoachFactsStore(CoachFactsRepository(w.api))
        facts.load()
        say("facts", facts)
        facts.facts.firstOrNull()?.let { facts.forget(it) }
        say("forgot", facts)
        facts.forgetAll()
        say("forgotAll", facts)
    }

    @Test
    fun `earlier conversations and what is remembered`() = overview("coach.stores") { w -> coachSteps(w) }

    @Test
    fun `a coach that refuses`() = overview("coach.stores.refused") { w -> coachSteps(w) }

    // MARK: - Insights

    @Test
    fun `scores and what goes along with what`() = overview("insights.stores") { w ->
        val derived = DerivedInsightsStore(DerivedMetricsRepository(w.api))
        derived.load()
        tellStep(
            "derived",
            listOf("${derived.metrics.size}", list(derived.presentable.map { it.metric }), "${derived.hasLoaded} ${derived.warming} ${derived.isLoading}"),
        )
        derived.loadSameTimeBaseline()
        derived.loadSameTimeBaseline()
        tellStep("sameTime", listOf(derived.sameTimeBaseline?.metric ?: "-", "${derived.sameTimeBaselineSettled}"))
        derived.clearOnLogout()
        val patterns = CorrelationsDiscoveryStore(CorrelationsDiscoveryRepository(w.api), PatternsRepository(w.api))
        fun look(step: String) = tellStep(
            step,
            listOf(
                "shown ${list(patterns.presentable.map { it.id })}", "closed ${list(patterns.dismissedPairs.map { it.id })}",
                "failed ${patterns.loadFailed} ${patterns.actionError != null}", "pending ${patterns.pendingIDs.size}",
                "back ${list(patterns.resurfacedIDs.sorted())}",
            ),
        )
        patterns.load()
        look("patterns")
        patterns.presentable.firstOrNull()?.let { patterns.setDismissed(true, `for` = it) }
        look("closed")
        patterns.refresh()
        look("resurfaced")
        patterns.dismissedPairs.firstOrNull()?.let { patterns.setDismissed(false, `for` = it) }
        look("without an id")
        patterns.clearOnLogout()
        look("gone")
    }

    private fun say(step: String, store: DailyBriefingStore) = tellStep(
        step,
        listOf(
            when (val state = store.emptyState) {
                null -> "text"
                DailyBriefingEmptyState.Preparing -> "preparing"
                DailyBriefingEmptyState.Withheld -> "withheld"
                is DailyBriefingEmptyState.Failed -> "failed ${state.failureClass ?: "-"}"
                DailyBriefingEmptyState.None -> "none"
            },
            "paragraph ${store.paragraphContent != null}", "fallback ${store.isUsingSummaryFallback}", "provider ${store.hasNoProvider}",
            "error ${word(store.error)}", "${store.isLoading} ${store.isGenerating} ${store.pollBudgetSpent}",
            "advice ${list(store.sortedRecommendations.map { it.severity.rawValue })}",
        ),
    )

    @Test
    fun `the briefing is asked for while somebody looks`() = overview("insights.briefingStore") { w ->
        val dashboard = DashboardRepository(w.api)
        val store = DailyBriefingStore(InsightsRepository(w.api))
        store.now = { clock }
        store.profileTimeZoneProvider = { berlin.timeZone }
        store.snapshotFetch = { dashboard.snapshotBriefing() }
        store.revalidationDelays = listOf(0.0, 0.0)
        store.sleep = {}
        say("before", store)
        store.briefingAvailable = { false }
        store.load()
        say("off", store)
        store.briefingAvailable = { true }
        store.consentGate = { false }
        store.load()
        store.consentGate = { true }
        // Nobody looks: the server is asked once.
        store.load()
        store.awaitRevalidation()
        say("read", store)
        store.surfaceAppeared()
        store.awaitRevalidation()
        say("askedOften", store)
        store.refreshIfStale()
        clock = noon.addingTimeInterval(16 * 60.0)
        store.surfaceDisappeared()
        store.refreshIfStale()
        store.awaitRevalidation()
        say("aged", store)
        store.refresh()
        say("written", store)
        store.clearOnLogout()
        say("gone", store)
    }
}
