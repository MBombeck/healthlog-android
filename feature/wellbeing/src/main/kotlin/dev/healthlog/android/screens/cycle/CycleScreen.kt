package dev.healthlog.android.screens.cycle

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextAlign
import dev.healthlog.android.designsystem.CyclePhasePalette
import dev.healthlog.android.designsystem.HLCard
import dev.healthlog.android.designsystem.HLCycleRing
import dev.healthlog.android.designsystem.HLDateFormat
import dev.healthlog.android.designsystem.HLErrorState
import dev.healthlog.android.designsystem.HLIconButton
import dev.healthlog.android.designsystem.HLLayout
import dev.healthlog.android.designsystem.HLNavigationPage
import dev.healthlog.android.designsystem.HLPage
import dev.healthlog.android.designsystem.HLSectionHeader
import dev.healthlog.android.designsystem.HLSectionRank
import dev.healthlog.android.designsystem.HLSpace
import dev.healthlog.android.designsystem.HLSyncStatusFooter
import dev.healthlog.android.designsystem.HLTabHeaderAction
import dev.healthlog.android.designsystem.HLTabHeaderActions
import dev.healthlog.android.designsystem.HLTextRole
import dev.healthlog.android.designsystem.HLTimeFormat
import dev.healthlog.android.designsystem.HlPullToRefresh
import dev.healthlog.android.designsystem.HlStateFreeArea
import dev.healthlog.android.designsystem.Sheet
import dev.healthlog.android.designsystem.Text
import dev.healthlog.android.designsystem.heroSide
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.designsystem.monthYear
import dev.healthlog.android.designsystem.relative
import dev.healthlog.android.models.UnitPreferences
import dev.healthlog.android.models.cycle.CalendarDayDTO
import dev.healthlog.android.models.cycle.CycleCalendarWindow
import dev.healthlog.android.models.cycle.CycleMaturity
import dev.healthlog.android.models.cycle.CyclePredictionProvenance
import dev.healthlog.android.models.cycle.CycleUpcomingContent
import dev.healthlog.android.screens.shared.OnForeground
import dev.healthlog.android.stores.CycleStore
import dev.healthlog.android.stores.dismissStartNotice
import dev.healthlog.android.util.Calendar
import dev.healthlog.android.util.HLClock
import dev.healthlog.android.util.ProfileDay
import dev.healthlog.android.util.Task
import dev.healthlog.android.util.UserDefaults
import dev.healthlog.android.util.localized
import java.time.Instant

internal object CycleScreen {
    /** "As of: yesterday, 14:20" */
    fun asOfText(date: Instant): String = localized("cycle.home.verdict.asOf", asOfStamp(date))

    /** Today and yesterday in words, older days as a date, each with the time. */
    fun asOfStamp(date: Instant, now: Instant = HLClock.now(), calendar: Calendar = Calendar.current): String {
        val daysAgo = calendar.days(from = calendar.startOfDay(date), to = calendar.startOfDay(now))
        if (daysAgo !in 0..1) return HLDateFormat.dateTime(date)
        return "${HLDateFormat.relative(date, now = now, calendar = calendar)}, ${HLTimeFormat.time(date, UserDefaults.standard)}"
    }

    /** The load failed, and there is nothing from before either. */
    fun isColdError(store: CycleStore): Boolean = store.lastError != null && store.calendar == null && store.cycles.isEmpty() &&
        store.prediction == null && store.offlinePrediction == null && store.verdict == null

    fun confirmedCycleCount(store: CycleStore): Int = store.cycles.count { !it.isPredicted }

    fun cyclesObserved(store: CycleStore): Int = store.calendar?.profile?.cyclesObserved ?: store.prediction?.cyclesObserved ?: confirmedCycleCount(store)

    fun suppressFertility(store: CycleStore): Boolean = CycleMaturity.suppressFertility(cyclesObserved(store), stillLearning = store.prediction?.stillLearning)
}

/**
 * The cycle: the ring with today on it, what comes next, the figures and the
 * charts, the calendar in which every day can be opened, and what the server
 * found. What it says about today is the server's word.
 */
@Composable
fun CycleScreen(
    store: CycleStore,
    units: UnitPreferences,
    onBack: () -> Unit,
    /** The cycle settings of the person's own server, see [CycleCalendarPage]. */
    calendarPage: String?,
) {
    var visibleMonth by rememberSaveable { mutableStateOf(HLClock.now()) }
    var captureDate by rememberSaveable { mutableStateOf<Instant?>(null) }
    var showCapture by rememberSaveable { mutableStateOf(false) }
    var showAdvancedSettings by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(Unit) { store.load() }
    // After a night in the background today is another day.
    OnForeground { Task { store.load() } }
    val phase = CycleScreenModel.phase(store.verdict?.verdict)
    val actions = if (store.isDisabled) {
        HLTabHeaderActions.none
    } else {
        val insights = store.insights
        val showsPatterns = insights != null && !insights.isLearning && (insights.headline != null || insights.rows.isNotEmpty())
        HLTabHeaderActions(
            HLTabHeaderAction.info(CycleInfo.content(phase, showsPatterns), identifier = "cycle.info"),
            HLTabHeaderAction.settings(localizedString("cycle.settings.title"), "cycle.home.advancedSettings") { showAdvancedSettings = true },
        )
    }
    HLNavigationPage(onBack, title = localizedString("cycle.home.title"), actions = actions) {
        HlPullToRefresh({ store.load() }) {
            HLPage {
                if (store.isDisabled) {
                    CycleTrackingOffCard()
                } else if (CycleScreen.isColdError(store)) {
                    HlStateFreeArea { HLErrorState(retry = { store.load() }) }
                } else {
                    for (section in CycleScreenSection.visible(hasPhase = phase != null)) {
                        CycleSection(section, store, units, phase, visibleMonth, onShiftMonth = { months ->
                            val moved = visibleMonth.atZone(HLClock.zone()).plusMonths(months).toInstant()
                            visibleMonth = moved
                            // A month that was not read yet is read now.
                            Task { store.showMonth(moved) }
                        }) { key ->
                            captureDate = ProfileDay.startOfDay(forKey = key, timeZone = ProfileDay.timeZone) ?: HLClock.now()
                            showCapture = true
                        }
                    }
                    HLSyncStatusFooter(screenLoading = store.isLoading)
                }
            }
        }
    }
    Sheet(showCapture, onDismiss = {
        showCapture = false
        Task { store.load() }
    }) { CycleCaptureSheet(store, units, initialDate = captureDate) }
    Sheet(showAdvancedSettings, onDismiss = { showAdvancedSettings = false }) { CycleAdvancedSettingsSheet(store, calendarPage) }
}

@Composable
private fun CycleSection(
    section: CycleScreenSection,
    store: CycleStore,
    units: UnitPreferences,
    phase: CyclePhasePalette.Phase?,
    month: Instant,
    onShiftMonth: (months: Long) -> Unit,
    onSelectDay: (String) -> Unit,
) {
    val today = CycleCalendarWindow.todayKey()
    val days = store.calendar?.days.orEmpty()
    when (section) {
        CycleScreenSection.ring -> HeroSection(store)
        CycleScreenSection.prediction -> CyclePredictionSummary(store.prediction, cyclesObserved = CycleScreen.cyclesObserved(store))
        CycleScreenSection.upcoming -> CycleUpcomingCard(
            CycleUpcomingContent.resolve(store.calendar?.projection, store.calendar?.projectionState, showsNextPeriod = !store.prediction?.nextPeriodStart.isNullOrEmpty()),
        )
        CycleScreenSection.statistics -> CycleStatsCard(store.stats, cyclesObserved = CycleScreen.confirmedCycleCount(store))
        CycleScreenSection.temperature -> CycleBBTChart(days, store.cycles, store.prediction, rawMode = store.profile?.rawChartMode ?: false, today = today, units = units)
        CycleScreenSection.history -> CycleHistoryChart(store.cycles, averageLength = store.stats?.avgLengthDays)
        CycleScreenSection.calendar -> CalendarSection(store, days, month, today, onShiftMonth, onSelectDay)
        CycleScreenSection.patterns -> CycleInsightsSection(store, units)
        CycleScreenSection.explainer -> if (phase != null) CyclePhaseExplainer(phase, dayOfCycle = store.verdict?.verdict?.dayOfCycle)
    }
}

// MARK: - The ring

@Composable
private fun HeroSection(store: CycleStore) {
    val snapshot = store.verdict
    val verdict = snapshot?.verdict
    val model = verdict?.let {
        CycleScreenModel.ringModel(
            it,
            store.prediction,
            centerTitle = CycleScreenModel.centerTitle(it, hasPrediction = store.prediction != null),
            centerSubtitle = CycleScreenModel.centerSubtitle(it),
            suppressFertility = CycleScreen.suppressFertility(store),
        )
    }
    if (snapshot == null || verdict == null) return CycleNoVerdictCard()
    if (model == null) return CycleLearningCard()
    Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(HLSpace.sm), Alignment.CenterHorizontally) {
        HLCycleRing(
            model,
            accessibilityLabel = localizedString("cycle.home.title"),
            accessibilityValue = "${model.centerTitle}, ${model.centerSubtitle}",
            // A fifth of it on each side is room for the light around the marker. In a low window the whole box is smaller.
            modifier = Modifier.size(HLLayout.heroSide(windowHeight = with(LocalDensity.current) { LocalWindowInfo.current.containerSize.height.toDp() })),
        )
        if (store.verdictIsRestored) HeroNote(CycleScreen.asOfText(snapshot.asOf), "cycle.home.verdictAsOf")
        if (store.predictionProvenance == CyclePredictionProvenance.onDevice) HeroNote(localizedString("cycle.home.prediction.onDevice"), "cycle.home.predictionProvenance")
    }
}

@Composable
private fun HeroNote(text: String, identifier: String) = Text(text, HLTextRole.footnote, Modifier.fillMaxWidth().testTag(identifier), multilineTextAlignment = TextAlign.Center)

// MARK: - The calendar

@Composable
private fun CalendarSection(store: CycleStore, days: List<CalendarDayDTO>, month: Instant, today: String, onShiftMonth: (Long) -> Unit, onSelectDay: (String) -> Unit) {
    val suppress = CycleScreen.suppressFertility(store)
    HLSectionHeader(localizedString("cycle.calendar.title"), rank = HLSectionRank.area)
    HLCard {
        Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(HLLayout.rowSpacing)) {
            store.startNotice?.let { CycleStartNoticeRow(it) { store.dismissStartNotice() } }
            Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                HLIconButton("chevron.left", localizedString("cycle.calendar.previousMonth")) { onShiftMonth(-1) }
                Text(HLDateFormat.monthYear(month), HLTextRole.cardTitle)
                HLIconButton("chevron.right", localizedString("cycle.calendar.nextMonth")) { onShiftMonth(1) }
            }
            CycleCalendarGrid(days, month, today, suppressFertility = suppress, onSelectDay = onSelectDay)
            CycleCalendarLegend(suppressFertility = suppress)
        }
    }
}

// inlined: hlRefresh, CycleSyncFooter, monthTitle: HlPullToRefresh, HLSyncStatusFooter and HLDateFormat.monthYear
// inlined: heroSection, verdictAsOfCaption, provenanceCaption, pageActions, info, calendarSection, upcomingContent, monthHeader, ringModel, currentPhase, shiftMonth, captureSheet, advancedSettingsSheet, reloadAfterCapture, section, content, windowHeight: in the page and its parts
// omitted: SectionRootHeader, hlSectionRootTitle: the sidebar of a wide window; the first version has one column everywhere
// inlined: role footnote 1 of 2: HeroNote draws both lines
