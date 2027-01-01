package dev.healthlog.android.screens.insights

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTag
import androidx.compose.ui.unit.dp
import dev.healthlog.android.designsystem.HLButton
import dev.healthlog.android.designsystem.HLCard
import dev.healthlog.android.designsystem.HLCardLayout
import dev.healthlog.android.designsystem.HLChartStyle
import dev.healthlog.android.designsystem.HLDrillRow
import dev.healthlog.android.designsystem.HLEmptyState
import dev.healthlog.android.designsystem.HLErrorState
import dev.healthlog.android.designsystem.HLInfoContent
import dev.healthlog.android.designsystem.HLLayout
import dev.healthlog.android.designsystem.HLLoadPhase
import dev.healthlog.android.designsystem.HLPage
import dev.healthlog.android.designsystem.HLRowButton
import dev.healthlog.android.designsystem.HLSectionHeader
import dev.healthlog.android.designsystem.HLSectionRank
import dev.healthlog.android.designsystem.HLSkeleton
import dev.healthlog.android.designsystem.HLSpace
import dev.healthlog.android.designsystem.HLStateContainer
import dev.healthlog.android.designsystem.HLSyncStatusFooter
import dev.healthlog.android.designsystem.HLTabHeader
import dev.healthlog.android.designsystem.HLTabHeaderAction
import dev.healthlog.android.designsystem.HLTabHeaderActions
import dev.healthlog.android.designsystem.HLTimeRange
import dev.healthlog.android.designsystem.HlPeriodBar
import dev.healthlog.android.designsystem.HlPullToRefresh
import dev.healthlog.android.designsystem.Sheet
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.medicalsources.MedicalSourceTopic
import dev.healthlog.android.models.MoodEntry
import dev.healthlog.android.models.MoodTagCatalog
import dev.healthlog.android.screens.coach.CoachLaunch
import dev.healthlog.android.screens.mood.EditMoodSheet
import dev.healthlog.android.screens.mood.MoodAnalysisContent
import dev.healthlog.android.screens.mood.MoodBetterDaysCard
import dev.healthlog.android.screens.mood.MoodFactorCrosstabCard
import dev.healthlog.android.screens.mood.MoodInfluenceCard
import dev.healthlog.android.screens.mood.MoodPeriod
import dev.healthlog.android.screens.mood.filter
import dev.healthlog.android.services.ai.CoachLaunchScope
import dev.healthlog.android.services.ai.CoachScopeSource
import dev.healthlog.android.stores.AppContainer
import dev.healthlog.android.stores.MoodRelationsStore
import dev.healthlog.android.util.Calendar
import dev.healthlog.android.util.localized

internal object InsightsMoodPage {
    /** From the first entry to the last, in days. */
    fun spanDays(of: List<MoodEntry>, calendar: Calendar = Calendar.current): Int {
        val days = of.map { calendar.startOfDay(it.recordedAt) }
        return calendar.days(from = days.minOrNull() ?: return 0, to = days.max())
    }

    /** A long history opens with more of it. */
    fun defaultPeriod(forSpanDays: Int): MoodPeriod = when {
        forSpanDays > 90 -> HLTimeRange.year
        forSpanDays > 30 -> HLTimeRange.sixMonths
        else -> HLTimeRange.month
    }

    /** On iOS every return to the app reads the entries, so there an empty list is an answer. Here it is one only once the server gave it. */
    fun phase(hasEntries: Boolean, didLoad: Boolean, hasFailed: Boolean, retry: suspend () -> Unit): HLLoadPhase = when {
        hasEntries -> HLLoadPhase.Loaded
        didLoad -> HLLoadPhase.Empty
        hasFailed -> HLLoadPhase.Error(retry)
        else -> HLLoadPhase.Loading
    }

    val info: HLInfoContent
        get() = HLInfoContent(
            title = localized("Mood"),
            identifier = "insights.mood.info.sheet",
            about = localized("insights.subPage.explainer.moodBody"),
            topic = MedicalSourceTopic.Mood,
            learnMoreConcept = "MOOD",
        )
}

/** The page of the mood: what the entries say, what goes along with them, and the way to all of them. */
@Composable
fun InsightsMoodPage(
    container: AppContainer,
    /** Null in the pager of the insights. */
    onBack: (() -> Unit)?,
    onShowFullHistory: () -> Unit,
    onLogMood: () -> Unit,
    /** Which cards the insights show. */
    onCustomize: () -> Unit,
    /** The cloud of mood and blood pressure, null while the server has none. */
    correlation: (@Composable () -> Unit)? = null,
    /** Null while the coach is held back. */
    onAskCoach: ((CoachLaunch) -> Unit)? = null,
    info: HLInfoContent = InsightsMoodPage.info,
) {
    val store = container.moodStore
    val relations = container.moodRelationsStore
    val catalogStore = container.moodTagCatalogStore
    var period by rememberSaveable { mutableStateOf(HLTimeRange.month) }
    var didAutoSelectPeriod by rememberSaveable { mutableStateOf(false) }
    var editing by remember { mutableStateOf<MoodEntry?>(null) }
    LaunchedEffect(Unit) {
        // The page is the first here to need the entries.
        store.revalidateIfStale()
        catalogStore.load()
    }
    LaunchedEffect(Unit) { relations.load() }
    // Once, from how far the entries reach. A choice stays.
    LaunchedEffect(store.entries.size) {
        if (didAutoSelectPeriod || store.entries.isEmpty()) return@LaunchedEffect
        didAutoSelectPeriod = true
        period = InsightsMoodPage.defaultPeriod(forSpanDays = InsightsMoodPage.spanDays(of = store.entries))
    }
    val head = @Composable {
        HLTabHeader(
            localizedString("Mood"),
            titleIdentifier = "insights.page.header.title.mood",
            actions = HLTabHeaderActions(
                listOfNotNull(
                    HLTabHeaderAction.info(info, identifier = "insights.mood.info"),
                    HLTabHeaderAction.settings(localizedString("Customise insights"), identifier = "insights.mood.settings", action = onCustomize),
                    onAskCoach?.let { ask ->
                        HLTabHeaderAction.coach("insights.mood.coach") { ask(CoachLaunch(localized("What does my mood pattern tell me?"), CoachLaunchScope(CoachScopeSource.mood))) }
                    },
                ),
            ),
        )
    }
    InsightsPageHead(onBack, head) {
        HlPeriodBar(HLTimeRange.entries, period, { period = it }, label = localizedString("Time range"), isShown = store.entries.isNotEmpty()) {
            HlPullToRefresh({
                store.load()
                relations.refresh()
            }) {
                HLPage {
                    if (!insightsInPager) head()
                    val phase = InsightsMoodPage.phase(store.entries.isNotEmpty(), store.didLoad, hasFailed = store.error != null) { store.load() }
                    HLStateContainer(phase, skeleton = { LoadingState() }, empty = { EmptyState(onLogMood) }) {
                        MoodAnalysisContent(
                            store, relations, catalogStore.catalog, period, onEdit = { editing = it }, onShowFullHistory = onShowFullHistory,
                            heatmapDrivenByPeriod = true, showsRecentSection = false,
                        )
                        RelationsBlock(relations, catalogStore.catalog)
                        if (correlation != null) {
                            HLSectionHeader(localizedString("Relationships"), rank = HLSectionRank.area)
                            correlation()
                        }
                        val inPeriod = period.filter(store.entries).size
                        MoodDrillDownRow(count = inPeriod, hasDataOutsideRange = inPeriod == 0 && store.entries.isNotEmpty(), onTap = onShowFullHistory)
                        HLSyncStatusFooter(screenLoading = store.isLoading)
                    }
                }
            }
        }
    }
    Sheet(editing, onDismiss = { editing = null }) { EditMoodSheet(it, store, catalogStore) { editing = null } }
}

/** What the server found beside the mood. When it could not be read, the page says so. */
@Composable
private fun RelationsBlock(relations: MoodRelationsStore, catalog: MoodTagCatalog) {
    if (relations.hasContent) {
        HLSectionHeader(localizedString("What shapes your mood"), rank = HLSectionRank.area)
        MoodInfluenceCard(relations.structuredInfluence, relations.flatInfluence, catalog)
        MoodBetterDaysCard(relations.betterDays, catalog)
        MoodFactorCrosstabCard(relations.factorCrosstab, catalog)
    } else if (relations.loadFailed) {
        HLErrorState(retry = { relations.refresh() }, Modifier.testTag("insights.mood.relations.loadFailed"), localizedString("insights.mood.relations.loadFailed"))
    }
}

/** The outline of the first cards. */
@Composable
private fun LoadingState() {
    val loading = localizedString("Loading")
    Column(Modifier.fillMaxWidth().clearAndSetSemantics { testTag = "insights.mood.loading"; contentDescription = loading }, Arrangement.spacedBy(HLLayout.cardGap)) {
        HLSkeleton(HLSkeleton.Shape.capsule, width = 180.dp, height = 18.dp)
        HLCard {
            Column(verticalArrangement = Arrangement.spacedBy(HLSpace.md)) {
                HLSkeleton(HLSkeleton.Shape.capsule, width = 160.dp, height = 32.dp)
                HLSkeleton(HLSkeleton.Shape.capsule, width = 120.dp, height = 14.dp)
            }
        }
        HLCard { HLSkeleton(height = HLChartStyle.heightRegular) }
    }
}

@Composable
private fun EmptyState(onLogMood: () -> Unit) = HLEmptyState("face.smiling", localizedString("No entries yet"), Modifier.testTag("insights.mood.empty")) {
    HLButton(
        localizedString("Log mood"), Modifier.testTag("insights.mood.empty.log"), systemImage = "face.smiling", variant = HLButton.Variant.secondary, action = onLogMood,
    )
}

/** The row at the end of the page. A mood is entered, not measured, so it counts entries. */
@Composable
internal fun MoodDrillDownRow(count: Int, onTap: () -> Unit, hasDataOutsideRange: Boolean = false) {
    val hint = localizedString("insights.mood.showAll.hint")
    HLCard(modifier = Modifier.testTag("insights.mood.showAll"), layout = HLCardLayout.rows) {
        HLRowButton(onTap, Modifier.semantics { onClick(hint) { onTap(); true } }) {
            HLDrillRow(localizedString("insights.mood.showAll"), count, hasEntriesOutsidePeriod = hasDataOutsideRange)
        }
    }
}

// inlined: AskCoachSheet, sheet 1 of 2, coachSeedOverride, coachScopeOverride, presentCoach, aiSurfacesVisible: the shell has the one sheet of the coach
// inlined: hlZoomTransition, coachZoom: the action is marked by its role, the coach's sheet takes it from there
// inlined: insights.mood.explainer: InsightsMoodPage.info
// inlined: correlationBlock, moodCorrelationPanel, insightsStore, presentSettings, SettingsInsightsCustomizationScreen: the shell hands them over, see InsightsDestinations.kt in :app
// inlined: inPager, pageHeader, headerActions: head in the page, and InsightsPageHead
// omitted: detail, %lld entries in the period, Entries outside the period, No entries: HLDrillRow words the count
// inlined: snappy 0.25: MoodHeatmapSection.kt, the part that changes with the period at once; the figures come when they are calculated, on iOS after that animation too
// inlined: MoodHistoryScreen, hlSheetPresentation: the stack opens the history, and the sheet knows its height
// inlined: autoSelectPeriodIfNeeded, entriesInRangeCount, relationsBlock, emptyState: in the page
// inlined: SettingsInsightsCustomizationScreen, MoodHistoryScreen, CorrelationsPanel: the app opens the pages and hands in the panel
// omitted: hlBeside: a wide window; the phone has one column
// omitted: snappy 0.25: the segments move as everywhere on Android
// inlined: hlSheetPresentation: Sheet
