package dev.healthlog.android.stores

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.SnapshotStateList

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

    /** A reminder's dose the list has not taken yet. */
    var pendingMedicationLanding: MedicationReminderLanding? by mutableStateOf(null)
        internal set

    /** Counts the wishes for the sheet that logs a mood, so that a second one opens it again. */
    var moodQuickEntryRequestCount by mutableIntStateOf(0)
        private set

    /** On the first page, so that the sheet lies over something a person knows. */
    fun requestMoodQuickEntry() {
        selectedTab = TabIdentifier.home
        homePath.clear()
        moodQuickEntryRequestCount += 1
    }

    fun openMedicationDetail(detail: MedicationDetailRoute) {
        selectedTab = TabIdentifier.meds
        medsPath.clear()
        medsPath += detail
    }
}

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

// omitted: MeasurementListRoute, MentalWellbeingRoute, PersonalRecordRoute, apply, askCoachRequestCount: requests to pages outside the proof, with the shell
// omitted: captureRequestCount, capturesThroughTab, consumeMeasurePrefillKind, consumePendingInsightsMetric: requests to pages outside the proof, with the shell
// omitted: consumePendingInviteToken, consumePendingRoute, deepLinkArrivalCount, focusedVisitId: requests to pages outside the proof, with the shell
// omitted: insightsMetricRequestCount, insightsRootRequestCount, inviteWhileSignedInNoticeCount: requests to pages outside the proof, with the shell
// omitted: isHiddenFromMedicationsList, isModuleEnabled, isMovingPagesForLayout, kind, measurePrefillRequestCount: requests to pages outside the proof, with the shell
// omitted: medicationQuickIntakeRequestCount, moduleOffNotice: requests to pages outside the proof, with the shell
// omitted: pendingInsightsMetricSlug, pendingInviteToken, pendingMeasurePrefillKind: requests to pages outside the proof, with the shell
// omitted: pendingRoute, refreshRequestCount, requestAppleHealthImport, requestAppleHealthSettings: requests to pages outside the proof, with the shell
// omitted: requestCapture, requestInsightsOverview, requestInsightsRoot, requestIntegration, requestMeasure: requests to pages outside the proof, with the shell
// omitted: requestMedicationQuickIntake, requestMentalWellbeingCheckIn, requestRefresh: requests to pages outside the proof, with the shell
// omitted: requestSettingsAssistant, requestSettingsIntegrations, sectionPaths, selectInsightsMetric: requests to pages outside the proof, with the shell
// omitted: selectInsightsSpecial, shellLayout, shellRequestMarks, showMeasurementList: requests to pages outside the proof, with the shell
// omitted: symptomQuickEntryRequestCount, timeline: requests to pages outside the proof, with the shell
// omitted: consumePendingScore, pendingScore, requestScore: a ring of the widget of iOS opens its score
