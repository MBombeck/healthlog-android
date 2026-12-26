package dev.healthlog.android.screens.custommetrics

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import dev.healthlog.android.designsystem.HLCard
import dev.healthlog.android.designsystem.HLCardLayout
import dev.healthlog.android.designsystem.HLDrillRow
import dev.healthlog.android.designsystem.HLHistoryRow
import dev.healthlog.android.designsystem.HLInfoContent
import dev.healthlog.android.designsystem.HLLoadPhase
import dev.healthlog.android.designsystem.HLNavigationPage
import dev.healthlog.android.designsystem.HLPage
import dev.healthlog.android.designsystem.HLReadingHero
import dev.healthlog.android.designsystem.HLReadingHeroStyle
import dev.healthlog.android.designsystem.HLRowButton
import dev.healthlog.android.designsystem.HLRowDetail
import dev.healthlog.android.designsystem.HLSectionHeader
import dev.healthlog.android.designsystem.HLSectionRank
import dev.healthlog.android.designsystem.HLStateContainer
import dev.healthlog.android.designsystem.HLSyncStatusFooter
import dev.healthlog.android.designsystem.HLTabHeader
import dev.healthlog.android.designsystem.HLTabHeaderAction
import dev.healthlog.android.designsystem.HLTabHeaderActions
import dev.healthlog.android.designsystem.HLTimeRange
import dev.healthlog.android.designsystem.HLValueFormat
import dev.healthlog.android.designsystem.HlPeriodBar
import dev.healthlog.android.designsystem.HlPullToRefresh
import dev.healthlog.android.designsystem.HlRowLink
import dev.healthlog.android.designsystem.Sheet
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.models.custommetrics.CustomMetricDTO
import dev.healthlog.android.models.custommetrics.CustomMetricEntryDTO
import dev.healthlog.android.models.custommetrics.bandStatus
import dev.healthlog.android.models.custommetrics.displayValue
import dev.healthlog.android.screens.charts.StatsRow
import dev.healthlog.android.screens.labs.BiomarkerChart
import dev.healthlog.android.screens.labs.LabsDateFormat
import dev.healthlog.android.stores.CustomMetricsStore
import dev.healthlog.android.util.ProfileDay
import dev.healthlog.android.util.UserDefaults
import dev.healthlog.android.util.localized

object CustomMetricDetailScreen {
    /** How many values stand on the page before the way to all of them. */
    const val inlinePreviewCount = 5

    /** The description of the person behind the (i), logging as the plus, the definition under "More". */
    fun pageActions(metric: CustomMetricDTO?, fullscreen: (() -> Unit)? = null, editDefinition: () -> Unit, logValue: () -> Unit): HLTabHeaderActions {
        if (metric == null) return HLTabHeaderActions.none
        return HLTabHeaderActions(
            listOfNotNull(
                metric.description?.takeIf { it.isNotEmpty() }?.let {
                    HLTabHeaderAction.info(HLInfoContent(metric.name, "customMetric.detail.info.sheet", about = it), "customMetric.detail.info")
                },
                fullscreen?.let { HLTabHeaderAction.fullScreen(localized("timeline.fullChart.open"), "customMetric.detail.fullscreen", it) },
                HLTabHeaderAction.more(identifier = "customMetric.detail.more") {
                    Button(localized("customMetric.detail.editDefinition"), "pencil", identifier = "customMetric.detail.gear", action = editDefinition)
                },
                HLTabHeaderAction.add(localized("customMetric.detail.logValue"), "customMetric.detail.add", logValue),
            ),
        )
    }

    /** In the zone of the account, as every time a person enters. */
    fun dateText(entry: CustomMetricEntryDTO, defaults: UserDefaults = UserDefaults.standard): String =
        LabsDateFormat.parse(entry.measuredAt)?.let { HLReadingHeroStyle.dateText(it, calendar = ProfileDay.calendar(ProfileDay.timeZone), defaults = defaults) } ?: entry.measuredAt
}

/** One own metric, in the order of every metric page: the latest value, the key figures, the chart, the latest values. */
@Composable
fun CustomMetricDetailScreen(store: CustomMetricsStore, metricID: String, onBack: () -> Unit, openValues: () -> Unit) {
    var range by rememberSaveable { mutableStateOf(HLTimeRange.standard) }
    var showEditor by remember { mutableStateOf(false) }
    var showEntrySheet by remember { mutableStateOf(false) }
    var showsFullscreen by remember { mutableStateOf(false) }
    var editingEntry: CustomMetricEntryDTO? by remember { mutableStateOf(null) }
    // Read from the store each time, so an edit shows here.
    val metric = store.metric(id = metricID)
    val allEntries = store.entries(`for` = metricID)
    val windowed = remember(allEntries, range) { CustomMetricSeries.windowed(allEntries, range) }
    LaunchedEffect(store, metricID) {
        // The page of a link stands without its list.
        if (store.metric(id = metricID) == null) store.load()
        store.loadEntries(metricID)
    }
    HLNavigationPage(onBack, pushedHead = metric?.name.orEmpty()) {
        HlPeriodBar(HLTimeRange.entries, range, { range = it }, label = localizedString("customMetric.detail.range.a11y")) {
            HlPullToRefresh(
                action = {
                    store.load()
                    store.loadEntries(metricID)
                },
            ) {
                HLPage {
                    if (metric != null) {
                        HLTabHeader(
                            metric.name, titleIdentifier = "insights.page.header.title.customMetric",
                            actions = CustomMetricDetailScreen.pageActions(
                                metric, fullscreen = { showsFullscreen = true }.takeIf { CustomMetricSeries.chartPoints(allEntries).size >= 2 },
                                editDefinition = { showEditor = true }, logValue = { showEntrySheet = true },
                            ),
                        )
                        val failed = CustomMetricsListScreen.showsLoadFailure(allEntries.isEmpty(), store.isLoadingEntries, store.lastError)
                        HLStateContainer(if (failed) HLLoadPhase.Error { store.loadEntries(metricID) } else HLLoadPhase.Loaded, skeleton = {}, empty = {}) {
                            LatestSlot(metric, allEntries.firstOrNull())
                            StatsRow(
                                StatsRow(
                                    CustomMetricSeries.stats(`for` = windowed), CustomMetricSeries.median(`for` = windowed), metric.unit,
                                    fractionDigits = CustomMetricSeries.statisticFractionDigits(metric.decimals),
                                ),
                            )
                            BiomarkerChart(
                                title = metric.name,
                                points = remember(windowed) { CustomMetricSeries.chartPoints(windowed) },
                                unit = metric.unit,
                                fractionDigits = CustomMetricSeries.fractionDigits(metric.decimals),
                                referenceLow = metric.targetLow,
                                referenceHigh = metric.targetHigh,
                                caption = CustomMetricSeries.inBandCount(windowed, metric)?.let { localizedString("customMetric.detail.inBandCount %lld %lld", it.inBand, it.total) },
                                period = range,
                                onPeriod = { range = it },
                                isFullscreen = showsFullscreen,
                                onFullscreen = { showsFullscreen = it },
                            )
                            RecentValuesSlot(metric, windowed, hasEntriesOutsidePeriod = allEntries.isNotEmpty(), edit = { editingEntry = it }, openValues)
                        }
                    }
                    HLSyncStatusFooter(screenLoading = store.isLoading || store.isLoadingEntries)
                }
            }
        }
    }
    if (metric == null) return
    Sheet(showEditor, onDismiss = { showEditor = false }) { CustomMetricEditorSheet(store, existing = metric) }
    Sheet(showEntrySheet, onDismiss = { showEntrySheet = false }) { CustomMetricEntrySheet(store, metric) }
    Sheet(editingEntry, onDismiss = { editingEntry = null }) { CustomMetricEntrySheet(store, metric, existing = it) }
}

@Composable
private fun LatestSlot(metric: CustomMetricDTO, latest: CustomMetricEntryDTO?) {
    if (latest == null) return
    HLSectionHeader(localizedString("Last measurement"), rank = HLSectionRank.area)
    HLReadingHero(
        latest.value?.let { HLValueFormat.number(it, fractionDigits = CustomMetricSeries.fractionDigits(metric.decimals)) },
        // The unit it was logged in, as everywhere else.
        unit = latest.unit, date = CustomMetricDetailScreen.dateText(latest), identifier = "customMetric.detail.latest",
        status = { CustomMetricBandBadge(latest.bandStatus(`in` = metric)) },
    )
}

@Composable
private fun RecentValuesSlot(metric: CustomMetricDTO, windowed: List<CustomMetricEntryDTO>, hasEntriesOutsidePeriod: Boolean, edit: (CustomMetricEntryDTO) -> Unit, openValues: () -> Unit) {
    // With nothing in the period iOS drops the row to all values as well, and with it the only way to them.
    if (windowed.isEmpty() && !hasEntriesOutsidePeriod) return
    HLSectionHeader(localizedString("customMetric.detail.recentValues"), rank = HLSectionRank.area)
    HLCard(layout = HLCardLayout.rows) {
        for (entry in windowed.take(CustomMetricDetailScreen.inlinePreviewCount)) {
            key(entry.id) { HLRowButton({ edit(entry) }, Modifier.testTag("customMetric.detail.row.${entry.id}")) { CustomMetricEntryRow(entry, metric) } }
        }
        HlRowLink(openValues, Modifier.testTag("customMetric.detail.allValues")) {
            HLDrillRow(localizedString("Show all measurements"), windowed.size, hasEntriesOutsidePeriod = hasEntriesOutsidePeriod)
        }
    }
}

/** One logged value: when, the note, the value in the unit it was logged with. */
@Composable
internal fun CustomMetricEntryRow(entry: CustomMetricEntryDTO, metric: CustomMetricDTO) = HLHistoryRow(
    LabsDateFormat.mediumDateTime(entry.measuredAt, ProfileDay.timeZone), entry.displayValue(metric.decimals), detail = HLRowDetail.text(entry.note),
    status = CustomMetricBandBadge.rowStatus(entry.bandStatus(`in` = metric)),
)

// inlined: header, latestSlot, statsSlot, chartSlot, recentValuesSlot, inBandCaption, valuesPhase: in the page, LatestSlot and RecentValuesSlot
// inlined: CustomMetricValuesScreen: MeasurementsDestinations, over openValues
// inlined: hlPushedPageHead: pushedHead of HLNavigationPage
// inlined: hlRefresh: HlPullToRefresh around the page
