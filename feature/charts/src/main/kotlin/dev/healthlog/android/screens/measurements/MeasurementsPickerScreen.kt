package dev.healthlog.android.screens.measurements

import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import dev.healthlog.android.designsystem.HLAdaptiveSegmentedPicker
import dev.healthlog.android.designsystem.HLButton
import dev.healthlog.android.designsystem.HLEmptyState
import dev.healthlog.android.designsystem.HLLayout
import dev.healthlog.android.designsystem.HLLazyBlock
import dev.healthlog.android.designsystem.HLLazyPage
import dev.healthlog.android.designsystem.HLNavigationPage
import dev.healthlog.android.designsystem.HLSectionHeader
import dev.healthlog.android.designsystem.HLSettingsActionRow
import dev.healthlog.android.designsystem.HLSpace
import dev.healthlog.android.designsystem.HLSyncStatusFooter
import dev.healthlog.android.designsystem.HlErrorBannerOverlay
import dev.healthlog.android.designsystem.HlPullToRefresh
import dev.healthlog.android.designsystem.hlSection
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.models.Measurement
import dev.healthlog.android.models.MetricKind
import dev.healthlog.android.models.UnitPreferences
import dev.healthlog.android.models.descriptor
import dev.healthlog.android.repositories.MeasurementsRepository
import dev.healthlog.android.repositories.availableKinds
import dev.healthlog.android.repositories.recentAll
import dev.healthlog.android.screens.charts.MetricDurationFormat
import dev.healthlog.android.stores.MeasurementsStore
import dev.healthlog.android.stores.delete
import dev.healthlog.android.stores.noteCorrectionSettled
import dev.healthlog.android.util.HLClock
import dev.healthlog.android.util.HLError
import dev.healthlog.android.util.Task
import dev.healthlog.android.util.localized
import dev.healthlog.android.util.timeIntervalSince
import java.time.Instant
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope

/** What the page opens. */
class MeasurementsPickerRoutes(
    val onBack: () -> Unit,
    /** Every reading of one metric. */
    val openList: (MetricKind) -> Unit,
    val openCustomMetrics: () -> Unit,
    /** The picker of what to log. */
    val logMeasurement: () -> Unit,
)

/** The `@State` of the page. */
class MeasurementsPickerModelState(internal val repo: MeasurementsRepository, private val store: MeasurementsStore) {
    enum class Mode(internal val titleKey: String) { byType("By type"), recent("Recent") }

    var mode by mutableStateOf(Mode.byType)
    internal var kindsWithData: Set<MetricKind> by mutableStateOf(emptySet())
        private set

    /** The latest readings of every kind. Loaded with the kinds, so that the switch asks for nothing. */
    var recentAll: List<Measurement> by mutableStateOf(emptyList())
    var isLoading by mutableStateOf(false)
        private set
    var error: HLError? by mutableStateOf(null)
        private set
    private var lastLoadedAt: Instant? = null

    /** What the store had written when this was read. The page is not composed while another lies on it. */
    private var writesAtLoad = store.settledWrites
    internal val settledWrites: Long get() = store.settledWrites
    internal fun noteCorrected() = store.noteCorrectionSettled()

    /** What the server has of all time, and what is in the latest rows, which are there without a connection too. */
    suspend fun load() {
        isLoading = true
        writesAtLoad = store.settledWrites
        try {
            coroutineScope {
                val allTime = async { availableKinds() }
                val recent = repo.recentAll(limit = chronoLimit)
                recentAll = recent
                kindsWithData = allTime.await() + recent.map { it.kind }
            }
            lastLoadedAt = HLClock.now()
            error = null
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (failure: HLError) {
            error = failure
        } finally {
            isLoading = false
        }
    }

    /** Without it the kinds of the latest rows still stand. */
    private suspend fun availableKinds(): Set<MetricKind> = try {
        repo.availableKinds()
    } catch (_: HLError) {
        emptySet()
    }

    internal suspend fun loadIfStale() {
        val isStale = lastLoadedAt?.let { HLClock.now().timeIntervalSince(it) >= 60 } ?: true
        if (kindsWithData.isEmpty() || isStale || writesAtLoad != store.settledWrites) load()
    }

    /** False brings the row back. A deletion that waits in the outbox keeps it away. */
    internal suspend fun deleteRecent(measurement: Measurement): Boolean {
        if (store.delete(measurement)) return true
        error = store.error
        return !MeasurementListModel.storeRolledBack(store.error)
    }

    private companion object {
        /** Wide enough that what a watch takes all day does not crowd out the rest. */
        const val chronoLimit = 400
    }
}

object MeasurementsPickerScreen {
    /** A score on a fixed scale has no unit: "of 21" alone reads like a cut-off fragment, the line names the scale. */
    fun unitLine(unit: String): String = if (unit == localized("metric.strain.ofTwentyOne")) localized("measurements.picker.scale21") else unit
}

/** Which metrics have readings, by type, and the latest readings of all of them. */
@Composable
fun MeasurementsPickerScreen(state: MeasurementsPickerModelState, units: UnitPreferences, routes: MeasurementsPickerRoutes) {
    // Again after a reading was logged or corrected, also on a page above this one.
    LaunchedEffect(state, state.settledWrites) { state.loadIfStale() }
    HLNavigationPage(routes.onBack, title = localizedString("Measurements")) {
        HlErrorBannerOverlay(state.error, retry = { Task { state.load() } }) {
            when (state.mode) {
                MeasurementsPickerModelState.Mode.byType -> state.ByTypeList(routes)
                MeasurementsPickerModelState.Mode.recent -> MeasurementsChronoFeed(
                    state.recentAll, { state.recentAll = it }, state.repo, units, state.isLoading, onDelete = state::deleteRecent, onRefresh = state::load,
                    openList = routes.openList, logMeasurement = routes.logMeasurement, above = { state.ModePicker() }, onCorrected = state::noteCorrected,
                )
            }
        }
    }
}

/** It scrolls with the page on Android, where the bar has no room of its own under it. */
@Composable
private fun MeasurementsPickerModelState.ModePicker() = HLAdaptiveSegmentedPicker(
    localizedString("Browse mode"), MeasurementsPickerModelState.Mode.entries, mode, { mode = it },
    { localizedString(it.titleKey) }, Modifier.testTag("measurements.picker.modeSwitch"),
)

@Composable
private fun MeasurementsPickerModelState.ByTypeList(routes: MeasurementsPickerRoutes) {
    val sections = MeasurementsPickerModel.sections(kindsWithData)
    HlPullToRefresh(action = { load() }) {
        HLLazyPage {
            item(key = "mode") { HLLazyBlock(Modifier.padding(bottom = HLSpace.sm)) { ModePicker() } }
            if (sections.isEmpty() && !isLoading) {
                item(key = "empty") { HLLazyBlock { NoMeasurementsYet("measurements.picker.empty", routes.logMeasurement) } }
            }
            for (section in sections) {
                hlSection(section.kinds, key = { it.rawValue }, headerKey = section.id, header = { HLSectionHeader(section.category?.label ?: localizedString("General")) }) { kind ->
                    HLSettingsActionRow(
                        kind.descriptor.title, HLSettingsActionRow.Presents.push, Modifier.testTag("measurements.picker.row.${kind.rawValue}"), icon = kind.descriptor.sfSymbol,
                        subtitle = MeasurementsPickerScreen.unitLine(MetricDurationFormat.axisUnit(kind.descriptor.unitLabel, kind = kind)),
                    ) { routes.openList(kind) }
                }
            }
            // The person's own metrics hang below: another kind of thing, outside the types of the server.
            hlSection(listOf("customMetrics"), key = { it }, headerKey = "customMetrics.gap", header = { Spacer(Modifier.padding(top = HLLayout.cardGap)) }) {
                HLSettingsActionRow(
                    localizedString("customMetric.list.title"), HLSettingsActionRow.Presents.push, Modifier.testTag("measurements.picker.customMetrics"),
                    icon = "chart.line.uptrend.xyaxis", subtitle = localizedString("customMetric.list.subtitle"), action = routes.openCustomMetrics,
                )
            }
            item(key = "sync") { HLLazyBlock(Modifier.padding(top = HLSpace.sm)) { HLSyncStatusFooter(screenLoading = isLoading) } }
        }
    }
}

/** The title says it; the button is the next step. */
@Composable
internal fun NoMeasurementsYet(identifier: String, log: () -> Unit) = HLEmptyState("tray", localizedString("No measurements yet"), Modifier.testTag(identifier)) {
    HLButton(localizedString("Log a measurement"), Modifier.testTag("$identifier.log"), systemImage = "plus", variant = HLButton.Variant.secondary, action = log)
}

// omitted: isTabRoot, pageWidth: the page as a tab of the sidebar on an iPad
// omitted: OwnMetricRoute, OwnMetricLinkScreen: a link from a widget or from Siri
// inlined: modePicker, byTypeList, customMetricsSection, row, sections: ModePicker and ByTypeList
// inlined: SectionRootHeader, hlSectionRootTitle, HLLayout.pageTop 0 of 1: the title of HLNavigationPage
// inlined: CustomMetricsListScreen, MeasurementListScreen: MeasurementsDestinations
// inlined: HLSettingsRow: HLRowLink of ByTypeList
// inlined: hlRefresh: HlPullToRefresh around the page
// inlined: hlFormRowSurface, HLSpace.xs 0 of 1: hlSection
// inlined: measurements.picker.empty.log: NoMeasurementsYet makes it from the name of the page
