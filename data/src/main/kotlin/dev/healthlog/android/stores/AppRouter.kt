package dev.healthlog.android.stores

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.SnapshotStateList
import dev.healthlog.android.models.MetricKind
import dev.healthlog.android.models.ModuleKey
import dev.healthlog.android.screens.insights.InsightsSpecialPage
import dev.healthlog.android.screens.insights.InsightsTabSlug

/** Which tab is open, and what lies on top of it. */
class AppRouter {
    /** Swift: `AuthenticatedShell.TabIdentifier`. */
    enum class TabIdentifier { home, measure, meds, insights, more }

    var selectedTab by mutableStateOf(TabIdentifier.home)

    // `NavigationPath` in Swift. The shell gives each one to its own display.
    val homePath: SnapshotStateList<Any> = mutableStateListOf()
    val medsPath: SnapshotStateList<Any> = mutableStateListOf()
    val insightsPath: SnapshotStateList<Any> = mutableStateListOf()
    val morePath: SnapshotStateList<Any> = mutableStateListOf()

    /** The visit to the timeline: its period, and whether the phone is turned for it. */
    val timeline = TimelineSession()

    /** A reminder's dose the list has not taken yet. */
    var pendingMedicationLanding: MedicationReminderLanding? by mutableStateOf(null)
        internal set

    /** Counts the wishes for the sheet that logs a mood, so that a second one opens it again. */
    var moodQuickEntryRequestCount by mutableIntStateOf(0)
        private set

    /** Counts the wishes for the form of a dose, as [moodQuickEntryRequestCount] does for a mood. */
    var medicationQuickIntakeRequestCount by mutableIntStateOf(0)
        private set
    var symptomQuickEntryRequestCount by mutableIntStateOf(0)
        internal set

    /** A wish for the coach of the insights. */
    var askCoachRequestCount by mutableIntStateOf(0)
        private set

    /** The insights are to stand on their first page. */
    var insightsRootRequestCount by mutableIntStateOf(0)
        private set
    var insightsMetricRequestCount by mutableIntStateOf(0)
        private set
    private var pendingInsightsMetricSlug: String? = null
    private var lastConsumedInsightsCount = 0
    var measurePrefillRequestCount by mutableIntStateOf(0)
        private set
    private var pendingMeasurePrefillKind: MetricKind? = null

    /** What the shell and its pages have acted on already. */
    internal var shellRequestMarks = ShellRequestMarks()

    /** Whether an area of the account is on. Null until the container set it. */
    var isModuleEnabled: ((ModuleKey) -> Boolean)? = null
    var moduleOffNotice: ModuleOffNotice? by mutableStateOf(null)
        internal set

    /** On the first page, so that the sheet lies over something a person knows. */
    fun requestMoodQuickEntry() {
        if (isOff(ModuleKey.mood)) return landOnHome(moduleOff = ModuleKey.mood)
        selectedTab = TabIdentifier.home
        homePath.clear()
        moodQuickEntryRequestCount += 1
    }

    fun requestMedicationQuickIntake() {
        if (isOff(ModuleKey.medications)) return landOnHome(moduleOff = ModuleKey.medications)
        selectedTab = TabIdentifier.home
        homePath.clear()
        medicationQuickIntakeRequestCount += 1
    }

    /** The form for one metric, over the first page. */
    fun requestMeasure(prefill: MetricKind) {
        selectedTab = TabIdentifier.home
        homePath.clear()
        pendingMeasurePrefillKind = prefill
        measurePrefillRequestCount += 1
    }

    fun consumeMeasurePrefillKind(): MetricKind? = pendingMeasurePrefillKind.also { pendingMeasurePrefillKind = null }

    /** The page of a metric in the insights, never a second one on the stack of the first page. A metric without one shows its values. */
    fun selectInsightsMetric(kind: MetricKind) {
        if (kind == MetricKind.mood) return selectInsightsSpecial(InsightsSpecialPage.mood)
        // Both variabilities share one place in the strip.
        val slug = InsightsTabSlug.slug(forKind = if (kind == MetricKind.hrvRMSSD) MetricKind.hrv else kind) ?: return showMeasurementList(kind)
        openInsights(slug)
    }

    fun selectInsightsSpecial(page: InsightsSpecialPage) = openInsights(page.slug)

    /** `.insights(metric:)` of a link: the page of a slug of the server. */
    fun openInsights(slug: String) {
        selectedTab = TabIdentifier.insights
        insightsPath.clear()
        pendingInsightsMetricSlug = slug
        insightsMetricRequestCount += 1
    }

    /** The page asked for, once. Null when nothing was asked. */
    fun consumePendingInsightsMetric(): String? {
        if (insightsMetricRequestCount <= lastConsumedInsightsCount) return null
        lastConsumedInsightsCount = insightsMetricRequestCount
        return pendingInsightsMetricSlug.also { pendingInsightsMetricSlug = null }
    }

    /** The values of one metric, under More. */
    fun showMeasurementList(kind: MetricKind) {
        selectedTab = TabIdentifier.more
        morePath.clear()
        morePath += MeasurementListRoute(kind)
    }

    /** From inside the insights: their first page. */
    fun requestInsightsRoot() {
        insightsPath.clear()
        insightsRootRequestCount += 1
    }

    /** From anywhere: the first page of the insights. */
    fun requestInsightsOverview() {
        selectedTab = TabIdentifier.insights
        requestInsightsRoot()
    }

    fun requestCoach() {
        selectedTab = TabIdentifier.insights
        insightsPath.clear()
        askCoachRequestCount += 1
    }

    fun openMedicationDetail(detail: MedicationDetailRoute) {
        selectedTab = TabIdentifier.meds
        medsPath.clear()
        medsPath += detail
    }
}

/** Every reading of one metric. */
data class MeasurementListRoute(val kind: MetricKind)

enum class MeasurementsRoute {
    /** Which metrics have readings, and the latest of all of them. */
    picker,

    /** The metrics of the person's own. */
    customMetrics,
}

/** One metric of the person's own: its page, or every value of it. */
data class CustomMetricRoute(val id: String, val showsAllValues: Boolean = false)

/** One medication, and where its page opens. */
data class MedicationDetailRoute(val id: String, val focus: Focus = Focus.overview) {
    enum class Focus {
        overview,

        /** Scrolls to the history. */
        history,

        /** Opens the history and stays on top. */
        compliance,
    }
}

// omitted: consumePendingScore, pendingScore, requestScore: a ring of the widget of iOS opens its score
// omitted: apply, applyImmediate, consumePendingRoute, consumePendingInviteToken, deepLinkArrivalCount, inviteWhileSignedInNoticeCount, pendingInviteToken, pendingRoute, medicationDetailRoute: no link opens a page of this app yet
// omitted: capturesThroughTab, captureRequestCount, requestCapture, requestRefresh, refreshRequestCount: the control centre, the shortcuts and the menu bar of iOS; here the tab opens the picker and the page has its own pull
// omitted: focusedVisitId, isMovingPagesForLayout, kind, sectionPaths, shellLayout: a wide window; the phone has one column
// omitted: isHiddenFromMedicationsList: MedicationVisibilityStore, which the reminder asks itself
// inlined: PersonalRecordRoute, MentalWellbeingRoute: MoreRoute and WellbeingRoute
// inlined: requestAppleHealthImport, requestAppleHealthSettings, requestIntegration, requestMentalWellbeingCheckIn, requestSettingsAssistant, requestSettingsIntegrations: openSettings and the routes of More
