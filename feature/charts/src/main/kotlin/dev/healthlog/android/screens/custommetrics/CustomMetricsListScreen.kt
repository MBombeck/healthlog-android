package dev.healthlog.android.screens.custommetrics

import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import dev.healthlog.android.designsystem.HLAsyncListErrorRow
import dev.healthlog.android.designsystem.HLAsyncListSkeletonRows
import dev.healthlog.android.designsystem.HLBadge
import dev.healthlog.android.designsystem.HLDeleteAction
import dev.healthlog.android.designsystem.HLEmptyState
import dev.healthlog.android.designsystem.HLLazyBlock
import dev.healthlog.android.designsystem.HLLazyPage
import dev.healthlog.android.designsystem.HLNavigationPage
import dev.healthlog.android.designsystem.HLRow
import dev.healthlog.android.designsystem.HLRowEdit
import dev.healthlog.android.designsystem.HLRowStatus
import dev.healthlog.android.designsystem.HLSpace
import dev.healthlog.android.designsystem.HLSyncStatusFooter
import dev.healthlog.android.designsystem.HLTabHeaderAction
import dev.healthlog.android.designsystem.HLTabHeaderActions
import dev.healthlog.android.designsystem.HLTextRole
import dev.healthlog.android.designsystem.HlPullToRefresh
import dev.healthlog.android.designsystem.HlRowActions
import dev.healthlog.android.designsystem.HlRowLink
import dev.healthlog.android.designsystem.HlStateFreeArea
import dev.healthlog.android.designsystem.Sheet
import dev.healthlog.android.designsystem.Text
import dev.healthlog.android.designsystem.hlSection
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.models.custommetrics.CustomMetricBandStatus
import dev.healthlog.android.models.custommetrics.CustomMetricDTO
import dev.healthlog.android.models.custommetrics.latestBandStatus
import dev.healthlog.android.models.custommetrics.latestDisplayValue
import dev.healthlog.android.models.custommetrics.targetBandDescription
import dev.healthlog.android.screens.labs.LabsDateFormat
import dev.healthlog.android.stores.CustomMetricsStore
import dev.healthlog.android.util.ProfileDay
import dev.healthlog.android.util.localized

object CustomMetricsListScreen {
    /** Nothing to show because the request failed, not because there is nothing. */
    fun showsLoadFailure(isEmpty: Boolean, isLoading: Boolean, lastError: String?): Boolean = isEmpty && !isLoading && lastError != null
}

/** The metrics a person defined, each with its latest value. No module switches them off. */
@Composable
fun CustomMetricsListScreen(store: CustomMetricsStore, onBack: () -> Unit, openMetric: (id: String) -> Unit) {
    var showEditor by remember { mutableStateOf(false) }
    var editingMetric: CustomMetricDTO? by remember { mutableStateOf(null) }
    LaunchedEffect(store) { store.load() }
    val undoMessage = localizedString("customMetric.delete.undo")
    val actions = HLTabHeaderActions(HLTabHeaderAction.add(localizedString("customMetric.action.add"), "customMetric.list.add") { showEditor = true })
    HLNavigationPage(onBack, title = localizedString("customMetric.list.title"), actions = actions) {
        HlPullToRefresh(action = { store.load() }) {
            HLLazyPage {
                when {
                    store.metrics.isNotEmpty() -> {
                        hlSection(store.metrics, key = { it.id }) { metric ->
                            // It holds values, so it asks first.
                            val delete = HLDeleteAction.confirmed(localizedString("customMetric.delete.confirm.title"), localizedString("customMetric.delete.confirm.message")) {
                                store.deleteMetric(metric.id, undoMessage)
                            }
                            HlRowActions(delete, HLRowEdit(localizedString("customMetric.action.edit")) { editingMetric = metric }) { row ->
                                HlRowLink({ openMetric(metric.id) }, row.testTag("customMetrics.row.${metric.id}")) { CustomMetricRow(metric) }
                            }
                        }
                        item(key = "footer") { HLLazyBlock(Modifier.padding(top = HLSpace.sm)) { Text(localizedString("customMetric.list.footer"), HLTextRole.footnote) } }
                    }
                    CustomMetricsListScreen.showsLoadFailure(isEmpty = true, store.isLoading, store.lastError) ->
                        item(key = "error") { HLLazyBlock { HlStateFreeArea { HLAsyncListErrorRow { store.load() } } } }
                    // iOS leaves the page blank until the first answer.
                    store.isLoading || !store.hasLoaded -> item(key = "loading") { HLLazyBlock { HLAsyncListSkeletonRows() } }
                    // No button: the plus in the bar makes the first one.
                    else -> item(key = "empty") {
                        HLLazyBlock {
                            HlStateFreeArea {
                                HLEmptyState("chart.line.uptrend.xyaxis", localizedString("customMetric.empty.title"), Modifier.testTag("customMetrics.empty"), localizedString("customMetric.empty.message"))
                            }
                        }
                    }
                }
                item(key = "sync") { HLLazyBlock(Modifier.padding(top = HLSpace.sm)) { HLSyncStatusFooter(screenLoading = store.isLoading) } }
            }
        }
    }
    Sheet(showEditor, onDismiss = { showEditor = false }) { CustomMetricEditorSheet(store, existing = null) }
    Sheet(editingMetric, onDismiss = { editingMetric = null }) { CustomMetricEditorSheet(store, existing = it) }
}

/** The name and when it was last logged, or the range while it never was; the latest value at the right. */
@Composable
internal fun CustomMetricRow(metric: CustomMetricDTO) {
    val detail = metric.latest?.measuredAt?.takeIf { it.isNotEmpty() }?.let { LabsDateFormat.mediumDate(it, ProfileDay.timeZone) } ?: metric.targetBandDescription
    val spoken = if (metric.latest == null) {
        localizedString("customMetric.row.a11y.noValues %@", metric.name)
    } else {
        localizedString("customMetric.row.a11y %@ %@", metric.name, metric.latestDisplayValue)
    }
    HLRow(
        metric.name, Modifier.clearAndSetSemantics { contentDescription = spoken }, detail = detail, value = metric.latestDisplayValue,
        status = CustomMetricBandBadge.rowStatus(metric.latestBandStatus),
    )
}

/** Where a value lies in the person's own range. Information, never an alarm. */
object CustomMetricBandBadge {
    fun rowStatus(status: CustomMetricBandStatus): HLRowStatus? = if (status == CustomMetricBandStatus.unknown) null else HLRowStatus(label(status), tone = tone(status))

    fun label(status: CustomMetricBandStatus): String = when (status) {
        CustomMetricBandStatus.inBand -> localized("customMetric.band.inBand")
        CustomMetricBandStatus.below -> localized("customMetric.band.below")
        CustomMetricBandStatus.above -> localized("customMetric.band.above")
        CustomMetricBandStatus.unknown -> ""
    }

    fun tone(status: CustomMetricBandStatus): HLBadge.Tone = when (status) {
        CustomMetricBandStatus.inBand -> HLBadge.Tone.success
        CustomMetricBandStatus.below, CustomMetricBandStatus.above -> HLBadge.Tone.info
        CustomMetricBandStatus.unknown -> HLBadge.Tone.neutral
    }
}

@Composable
internal fun CustomMetricBandBadge(status: CustomMetricBandStatus) {
    if (status != CustomMetricBandStatus.unknown) HLBadge(CustomMetricBandBadge.label(status), tone = CustomMetricBandBadge.tone(status))
}

// inlined: emptyState, subtitle, accessibilityText: in the page and in CustomMetricRow
// inlined: CustomMetricDetailScreen: MeasurementsDestinations, over openMetric
// inlined: hlSwipeDelete, HLAsyncListErrorRow: HlRowActions, and the row of the list named "error"
// inlined: hlFormRowSurface: hlSection
// inlined: hlRefresh: HlPullToRefresh around the page
