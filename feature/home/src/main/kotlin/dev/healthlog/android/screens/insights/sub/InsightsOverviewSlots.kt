package dev.healthlog.android.screens.insights.sub

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.key
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.testTag
import dev.healthlog.android.designsystem.HLButton
import dev.healthlog.android.designsystem.HLCard
import dev.healthlog.android.designsystem.HLEmptyState
import dev.healthlog.android.designsystem.HLInlineProgress
import dev.healthlog.android.designsystem.HLLoadPhase
import dev.healthlog.android.designsystem.HLProseBlock
import dev.healthlog.android.designsystem.HLSectionHeader
import dev.healthlog.android.designsystem.HLSectionRank
import dev.healthlog.android.designsystem.HLSpace
import dev.healthlog.android.designsystem.HLStateContainer
import dev.healthlog.android.designsystem.HLSyncStatusFooter
import dev.healthlog.android.designsystem.HLTabHeader
import dev.healthlog.android.designsystem.HLTabHeaderAction
import dev.healthlog.android.designsystem.HLTabHeaderActions
import dev.healthlog.android.designsystem.HLTextRole
import dev.healthlog.android.designsystem.Text
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.designsystem.month
import dev.healthlog.android.models.AICapabilityKey
import dev.healthlog.android.models.DailyBriefingEmptyState
import dev.healthlog.android.models.DismissedHint
import dev.healthlog.android.models.InsightsLayoutSectionId
import dev.healthlog.android.models.MetricKind
import dev.healthlog.android.models.ModuleKey
import dev.healthlog.android.models.NarrativeDTO
import dev.healthlog.android.models.of
import dev.healthlog.android.models.visibleSectionIds
import dev.healthlog.android.repositories.recent
import dev.healthlog.android.screens.coach.CoachCadenceSuggestionsSection
import dev.healthlog.android.screens.coach.CoachReengageCard
import dev.healthlog.android.screens.dashboard.tiles.DashboardHRVTileSource
import dev.healthlog.android.screens.dashboard.tiles.TileTrendVerdicts
import dev.healthlog.android.screens.insights.InsightsDoors
import dev.healthlog.android.screens.insights.InsightsEmptyState
import dev.healthlog.android.screens.insights.InsightsSkeletonContent
import dev.healthlog.android.screens.labs.LabsChangesAccountHint
import dev.healthlog.android.screens.labs.LabsChangesCard
import dev.healthlog.android.screens.timeline.text
import dev.healthlog.android.stores.AppContainer
import dev.healthlog.android.stores.DailyBriefingStore
import dev.healthlog.android.stores.ModuleGate
import dev.healthlog.android.stores.aiMode
import dev.healthlog.android.stores.measurementsStore
import dev.healthlog.android.stores.resolvedAIProvider
import dev.healthlog.android.util.Task

// Each section reads its own stores, so a change draws that section again and not the page.

/** The head of the overview: its name, and the ways to its order and to the coach. */
@Composable
fun InsightsOverviewHeader(container: AppContainer, doors: InsightsDoors) = HLTabHeader(
    localizedString("Insights"), titleIdentifier = "insights.page.header.title.overview",
    actions = HLTabHeaderActions(
        listOfNotNull(
            // Without a value there is nothing to order.
            HLTabHeaderAction.settings(localizedString("Customise insights"), "insights.header.customiseMenu", action = doors.openCustomization)
                .takeIf { container.insightsTargetsStore.targets.isNotEmpty() },
            when {
                doors.askCoach != null -> HLTabHeaderAction.coach("InsightsScreen.askCoachCollapsedCoin.header", doors.askCoach)
                // The coach only waits for a consent: the same place asks for it.
                coachReengageAvailable(container) ->
                    HLTabHeaderAction.button(HLTabHeaderAction.Role.coach, "sparkles", localizedString("Enable the coach"), "InsightsScreen.enableCoachCoin.header") { reengageCoach(container) }
                else -> null
            },
        ),
    ),
)

private fun coachReengageAvailable(container: AppContainer): Boolean {
    val gate = container.aiCapabilityGate
    val config = container.aiProviderStore.config
    val provider = container.resolvedAIProvider
    return InsightsCoachReengage.isCoachReengageAvailable(
        consent = gate.account?.consent,
        provider = gate.account?.provider,
        aiMode = container.aiMode,
        coachCapability = if (gate.reportsCapabilities) gate.state(AICapabilityKey.coach) else null,
        resolvedProvider = provider,
        hasConsentForProvider = container.aiConsentStore.hasConsent(`for` = provider),
        isServerManagedAvailable = config?.usesProviderOpaqueAIConsent == true,
        hasServerManagedConsent = container.aiConsentStore.hasServerManagedConsent(),
        isAIExplicitlyUnavailable = config?.isAIExplicitlyUnavailable == true,
    )
}

/** Asks once more, also after a no: the shell shows the question. */
private fun reengageCoach(container: AppContainer) = container.aiConsentStore.requestExplicitPrompt()

/** The way back to the coach, and what it proposed to measure. */
@Composable
fun InsightsCoachSlot(container: AppContainer) {
    val hints = container.overview.dismissedHintsStore
    val request = DismissedHint(DismissedHint.Family.aiConsentRequest)
    if (coachReengageAvailable(container) && !hints.isDismissed(request)) {
        LaunchedEffect(hints) { hints.refresh() }
        CoachReengageCard(onDismiss = if (hints.isAvailable) ({ Task { hints.dismiss(request) } }) else null) { reengageCoach(container) }
    }
    if (container.moduleGate.isEnabled(ModuleKey.coach) && container.overview.offersCoach) CoachCadenceSuggestionsSection(container.overview.coachCadenceSuggestionsStore)
}

/** The rest of the scores, those without a ring. */
@Composable
fun InsightsWellnessScoresSlot(container: AppContainer, doors: InsightsDoors) {
    if (InsightsOverviewGate.isVisible(InsightsOverviewDataSlot.wellnessScores, container.moduleGate)) {
        InsightsScoreCardsBlock(container.overview.derivedInsightsStore.metrics, container, doors)
    }
}

@Composable
fun InsightsSignalsSlot(container: AppContainer) {
    if (InsightsOverviewGate.isVisible(InsightsOverviewDataSlot.signals, container.moduleGate)) {
        InsightsSignalsOfTheDaySection(container.overview.derivedInsightsStore.metrics)
    }
}

/**
 * The briefing of the day, why there is none yet, or the review of the week.
 * It is the one section the module "AI analysis" owns. Without a provider the
 * store knows no empty state, and then nothing stands here.
 */
@Composable
fun InsightsDailyBriefingSlot(container: AppContainer) {
    if (!container.moduleGate.isEnabled(ModuleKey.insights)) return
    val briefing = container.overview.dailyBriefingStore
    val narrative = container.overview.narrativeStore
    when (val content = InsightsDailyBriefingContent.of(briefing.paragraphContent, briefing.emptyState, { narrative.narrative(it)?.text })) {
        is InsightsDailyBriefingContent.Briefing -> {
            HLSectionHeader(localizedString("insights.overview.dailyBriefing.title"), rank = HLSectionRank.area)
            HLCard { Prose(content.text) }
        }
        is InsightsDailyBriefingContent.Empty -> {
            HLSectionHeader(localizedString("insights.overview.dailyBriefing.title"), rank = HLSectionRank.area)
            Box(Modifier.fillMaxWidth().testTag("insights.overview.dailyBriefing.empty")) { BriefingEmptyState(content.state, briefing) }
        }
        is InsightsDailyBriefingContent.Review -> {
            // The review of a period is no briefing of the day, so it has a name of its own.
            HLSectionHeader(localizedString("insights.overview.review.title"), rank = HLSectionRank.area)
            HLCard {
                Column(verticalArrangement = Arrangement.spacedBy(HLSpace.xs)) {
                    Text(localizedString(if (content.period == NarrativeDTO.Period.week) "insights.overview.review.week" else "insights.overview.review.month"), HLTextRole.note)
                    Prose(content.text)
                }
            }
        }
        null -> {}
    }
}

@Composable
private fun BriefingEmptyState(state: DailyBriefingEmptyState, store: DailyBriefingStore) {
    val generate = @Composable { title: String ->
        HLButton(
            localizedString(title), Modifier.testTag("insights.overview.dailyBriefing.generate"), systemImage = "sparkles", variant = HLButton.Variant.secondary,
            isLoading = store.isGenerating,
        ) { Task { store.refresh() } }
    }
    when (state) {
        DailyBriefingEmptyState.Preparing -> HLInlineProgress(localizedString("insights.dailyBriefing.preparing"))
        is DailyBriefingEmptyState.Failed -> HLEmptyState(
            "sparkles", localizedString("insights.dailyBriefing.failed.title"), message = localizedString(InsightsDailyBriefingContent.failureHint(state.failureClass)),
        ) { generate("insights.dailyBriefing.retry") }
        DailyBriefingEmptyState.Withheld -> HLEmptyState(
            "sparkles", localizedString("insights.dailyBriefing.withheld.title"), message = localizedString("insights.dailyBriefing.withheld.ungrounded"),
        ) { generate("insights.dailyBriefing.retry") }
        DailyBriefingEmptyState.None -> HLEmptyState(
            "sparkles", localizedString("insights.dailyBriefing.empty.title"), message = localizedString("insights.dailyBriefing.empty.body"),
        ) { generate("insights.dailyBriefing.generate") }
    }
}

@Composable
private fun Prose(text: String) = HLProseBlock(text, Modifier.testTag("insights.overview.generalHealthReport"))

/** What stands in the section of the briefing. */
sealed interface InsightsDailyBriefingContent {
    data class Briefing(val text: String) : InsightsDailyBriefingContent

    data class Empty(val state: DailyBriefingEmptyState) : InsightsDailyBriefingContent

    data class Review(val text: String, val period: NarrativeDTO.Period) : InsightsDailyBriefingContent

    companion object {
        /** The briefing first, then the reason why there is none, then the review of the week, then of the month. Null for nothing. */
        fun of(paragraph: String?, emptyState: DailyBriefingEmptyState?, review: (NarrativeDTO.Period) -> String?): InsightsDailyBriefingContent? =
            paragraph?.let(::Briefing)
                ?: emptyState?.let(::Empty)
                ?: listOf(NarrativeDTO.Period.week, NarrativeDTO.Period.month).firstNotNullOfOrNull { period -> review(period)?.let { Review(it, period) } }

        /** The hint for a class of failure, as the web app words it. */
        fun failureHint(failureClass: String?): String = when (failureClass) {
            "timeout" -> "insights.dailyBriefing.failed.timeout"
            "auth" -> "insights.dailyBriefing.failed.provider"
            "rate-limit" -> "insights.dailyBriefing.failed.rateLimit"
            else -> "insights.dailyBriefing.failed.generic"
        }
    }
}

/** Placeholder, empty page or the sections, with the banner of a failed read over them and the state of the sync under them. */
@Composable
fun InsightsOverviewBody(container: AppContainer, doors: InsightsDoors) {
    val store = container.insightsStore
    val measurements = container.bodyData.measurementsStore
    val hasRecordedData = measurements.recent.isNotEmpty() || (store.comprehensive?.digest?.totalMeasurements ?: 0) > 0
    val knowsNothing = store.comprehensive == null && measurements.recent.isEmpty() && container.overview.healthScoreStore.score == null &&
        container.insightsTargetsStore.targets.isEmpty() && container.moodStore.entries.isEmpty()
    val phase = when {
        knowsNothing && store.error == null -> HLLoadPhase.Loading
        InsightsEmptyState.resolve(store.comprehensive != null, store.isLoading, store.error != null, hasRecordedData) == InsightsEmptyState.needsData -> HLLoadPhase.Empty
        else -> HLLoadPhase.Loaded
    }
    HLStateContainer(phase, skeleton = { InsightsSkeletonContent() }, empty = {
        HLEmptyState(
            "sparkles", localizedString("No insights yet"), Modifier.testTag("insights.empty"),
            localizedString("Insights appear once enough data is logged — capture more measurements."),
        )
    }) {
        // The scores stand above every section and are not part of their order.
        InsightsScoreHeadSlot(container, doors)
        InsightsCoachSlot(container)
        for (id in container.overview.insightsLayoutStore.layout.visibleSectionIds) key(id) { Section(id, container, doors) }
        // Last, so that it does not compete with the health above it.
        InsightsCorrelationsSlot(container, doors)
    }
    HLSyncStatusFooter(screenLoading = store.isLoading)
}

/** One section by its id of the server. An id this app draws nowhere is left out. */
@Composable
private fun Section(id: String, container: AppContainer, doors: InsightsDoors) {
    val signals = container.overview.clinicalSignalsStore
    when (id) {
        InsightsLayoutSectionId.wellnessScores -> InsightsWellnessScoresSlot(container, doors)
        InsightsLayoutSectionId.dailyBriefing -> InsightsDailyBriefingSlot(container)
        InsightsLayoutSectionId.vitals -> InsightsVitalsSlot(container, doors)
        InsightsLayoutSectionId.cycleSummary -> InsightsCycleTile(container.cycleStore, container.cycleGate.isCycleTrackingAvailable, doors.openCycle)
        InsightsLayoutSectionId.signals -> InsightsSignalsSlot(container)
        InsightsLayoutSectionId.rhythmEvents ->
            if (InsightsOverviewGate.isVisible(InsightsOverviewDataSlot.rhythmEvents, container.moduleGate)) InsightsRhythmEventsCard(container.overview.rhythmEventsStore.events)
        InsightsLayoutSectionId.healthStatus ->
            if (InsightsOverviewGate.isVisible(InsightsOverviewDataSlot.healthStatus, container.moduleGate)) InsightsHealthStatusCard(signals.healthStatus)
        InsightsLayoutSectionId.breathing ->
            if (InsightsOverviewGate.isVisible(InsightsOverviewDataSlot.breathing, container.moduleGate)) InsightsBreathingScreeningCard(signals.breathing)
        InsightsLayoutSectionId.labsChanges -> InsightsLabsChangesSlot(container)
    }
}

/** The sections that show data of the server. None of them asks whether AI is on. */
enum class InsightsOverviewDataSlot {
    wellnessScores, signals, rhythmEvents, healthStatus, breathing, labsChanges, correlations,
    ;

    /** The module that owns the data. Null when no module can take it away. */
    val owningModule: ModuleKey?
        get() = when (this) {
            breathing -> ModuleKey.sleep
            labsChanges -> ModuleKey.labs
            wellnessScores, signals, rhythmEvents, healthStatus, correlations -> null
        }
}

object InsightsOverviewGate {
    fun isVisible(slot: InsightsOverviewDataSlot, gate: ModuleGate): Boolean = slot.owningModule?.let(gate::isEnabled) ?: true
}

// From `InsightsOverviewSlots+Build4.swift`.

@Composable
fun InsightsLabsChangesSlot(container: AppContainer) {
    val hints = container.overview.dismissedHintsStore
    val changes = container.overview.clinicalSignalsStore.labsChanges
    val latestDate = changes?.latestDate
    if (!InsightsOverviewGate.isVisible(InsightsOverviewDataSlot.labsChanges, container.moduleGate) || LabsChangesAccountHint.isClosed(latestDate, `in` = hints)) return
    if (changes == null) return
    LabsChangesCard(changes, onDismiss = if (LabsChangesAccountHint.closesOnAccount(latestDate, `in` = hints)) ({ Task { LabsChangesAccountHint.close(latestDate, `in` = hints) } }) else null)
}

/** The vital signs with the colours of the start page. */
@Composable
fun InsightsVitalsSlot(container: AppContainer, doors: InsightsDoors) {
    val store = container.overview.dashboardStore
    val blocked = container.moduleGate.dashboardDisabledMetricKinds()
    InsightsVitalsDashboard(
        InsightsVitalsDashboard.tiles(
            from = store.summary?.metrics.orEmpty(),
            units = container.settingsStore.unitPreferences,
            verdicts = TileTrendVerdicts(container.insightsTargetsStore.response, container.overview.dailyBriefingStore.snapshotBriefing, container.insightsStore.digest, container.settingsStore.unitPreferences),
            hrvMeasure = DashboardHRVTileSource.measure(
                family = container.overview.recoveryInsightsStore.family, rmssdState = store.metricStates[MetricKind.hrvRMSSD], blocked = blocked,
            ),
        ),
        container,
        onSelect = doors.openMetric,
    )
}

// inlined: InsightsRhythmEventsSlot, InsightsHealthStatusSlot, InsightsBreathingSlot, section, loadedContent, phase, isShowingInitialSkeleton: in the body and its sections
// inlined: Content, content, emptyState, generateButton, prose, reviewCaption, insightsModuleEnabled: the section of the briefing
// omitted: InsightsServerDerivedOverview: its two halves stand in their own sections
// omitted: InsightsOverviewColumns, side, reordering: two columns on a wide page, a phone has one
// inlined: onAskCoach, coachModuleEnabled, consentRequestDismissed, dismissConsentRequest: InsightsDoors and InsightsCoachSlot
// omitted: coachHeroDismissed: nothing sets it any more
// inlined: onCustomize, onSelectMetric, onSelectMood: InsightsDoors
// inlined: hlErrorBannerOverlay: InsightsScreen.kt
// omitted: HLPageFlow, hlPageColumn: a wide window; the phone has one column
// inlined: InsightsRhythmEventsSlot, InsightsHealthStatusSlot, InsightsBreathingSlot: the sections above
// inlined: correlationsActionError, correlationsDismissed, correlationsPendingIDs, correlationsTested, onSetCorrelationDismissed: InsightsCorrelationsSlot.kt
// inlined: derivedMetricsAll, showsCorrelations, showsSignals: each section asks its own store
