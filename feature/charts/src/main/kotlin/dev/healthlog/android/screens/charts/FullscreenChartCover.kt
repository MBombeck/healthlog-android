package dev.healthlog.android.screens.charts

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import dev.healthlog.android.designsystem.HLColor
import dev.healthlog.android.designsystem.HLEmptyState
import dev.healthlog.android.designsystem.HLLayout
import dev.healthlog.android.designsystem.HLSheetScaffold
import dev.healthlog.android.designsystem.HLSheetSize
import dev.healthlog.android.designsystem.HLSpace
import dev.healthlog.android.designsystem.HlPeriodBar
import dev.healthlog.android.designsystem.LocalSafeAreaInsets
import dev.healthlog.android.designsystem.OrientationPolicy
import dev.healthlog.android.designsystem.hlGlassSource
import dev.healthlog.android.designsystem.hlScreenBackground
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.models.ChartContext
import dev.healthlog.android.models.MetricKind
import dev.healthlog.android.models.UnitPreferences
import dev.healthlog.android.models.displayName
import dev.healthlog.android.stores.ChartDetailRange
import dev.healthlog.android.stores.ChartDetailStore
import dev.healthlog.android.stores.chartCardPoints
import java.time.Instant

object FullscreenChartCover {
    /** Lets the phone turn while the chart has the whole screen, and gives the direction back afterwards. */
    fun applyOrientationPolicy(activity: Activity?): (allowed: Boolean) -> Unit {
        if (activity == null) return {}
        return { allowed -> activity.requestedOrientation = OrientationPolicy.mask(OrientationPolicy.isPad(activity.resources.configuration), allowsLandscape = allowed) }
    }

    fun activity(context: Context): Activity? = generateSequence(context) { (it as? ContextWrapper)?.baseContext }.filterIsInstance<Activity>().firstOrNull()
}

/** The chart alone on the screen, with the period under it. It shares the store of the page, so the period stays when it closes. */
@Composable
fun FullscreenChartCover(
    kind: MetricKind,
    store: ChartDetailStore,
    settingsUnits: UnitPreferences,
    selectedDate: Instant?,
    onSelect: (Instant?) -> Unit,
    context: ChartContext? = null,
    allowsLandscape: ((Boolean) -> Unit)? = null,
) {
    val host = LocalContext.current
    DisposableEffect(Unit) {
        val policy = allowsLandscape ?: FullscreenChartCover.applyOrientationPolicy(FullscreenChartCover.activity(host))
        policy(true)
        onDispose { policy(false) }
    }
    HLSheetScaffold(kind.displayName, size = HLSheetSize.Cover, closeIdentifier = "chartDetail.fullscreen.dismiss") {
        HlPeriodBar(ChartDetailRange.entries, store.range, { store.range = it }, label = localizedString("Time range")) {
            Box(Modifier.fillMaxSize().hlGlassSource().hlScreenBackground().padding(LocalSafeAreaInsets.current).padding(top = HLSpace.sm), Alignment.Center) {
                if (store.chartCardPoints.size >= 2) {
                    BoxWithConstraints(Modifier.fillMaxSize().padding(start = HLSpace.md, end = HLSpace.md, bottom = HLLayout.cardInset)) {
                        MetricChart(kind, store, store.effectiveUnits(settingsUnits), selectedDate, onSelect, context, HLColor.inkGraphite, height = maxHeight)
                    }
                } else {
                    // Only after another period was chosen in here: the page opens it over a drawn chart.
                    HLEmptyState("chart.line.flattrend.xyaxis", localizedString("No measurements in the selected range"), Modifier.testTag("chart.fullscreen.empty"))
                }
            }
        }
    }
}

// inlined: chart, contextContent, yDomain, snappy 0.35, hlAnimation, hlChartScrub, hlChartAxes: the card and this page draw the same MetricChart, which holds all of it
// inlined: emptyState: the card and this page draw the same MetricChart
// omitted: FullscreenChartDescriptor, makeChartDescriptor, updateChartDescriptor: a wrapper UIKit asks for
// inlined: FullscreenChartFrame: this page is the frame, it comes on its own with the second chart that needs it
