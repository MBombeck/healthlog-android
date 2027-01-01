package dev.healthlog.android.screens.charts

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import dev.healthlog.android.designsystem.HLEmptyState
import dev.healthlog.android.designsystem.HLLayout
import dev.healthlog.android.designsystem.HLRangeOption
import dev.healthlog.android.designsystem.HLSheetScaffold
import dev.healthlog.android.designsystem.HLSheetSize
import dev.healthlog.android.designsystem.HLSpace
import dev.healthlog.android.designsystem.HLZoomTransitionRule
import dev.healthlog.android.designsystem.HlPeriodBar
import dev.healthlog.android.designsystem.HlZoomTransition
import dev.healthlog.android.designsystem.LocalSafeAreaInsets
import dev.healthlog.android.designsystem.OrientationPolicy
import dev.healthlog.android.designsystem.hlGlassSource
import dev.healthlog.android.designsystem.hlScreenBackground
import dev.healthlog.android.designsystem.localizedString

/**
 * The frame of every chart on the whole screen: the title and the cross, the
 * chart, the period bar of the page it opened from, and the one place where
 * the phone may turn. Where the chosen period holds no two readings it says so
 * and keeps the bar.
 */
@Composable
fun <Period : HLRangeOption> FullscreenChartFrame(
    title: String,
    periods: List<Period>,
    period: Period,
    onPeriod: (Period) -> Unit,
    hasCourse: Boolean,
    /** "As of 14:32" while the chart shows a stored state, see [StoredStateLine]. */
    age: String? = null,
    plot: @Composable () -> Unit,
) = Cover(title) {
    HlPeriodBar(periods, period, onPeriod, label = localizedString("Time range")) { Plot(hasCourse, age, plot) }
}

/** The same for a page with one fixed window: there is no period to choose here either. */
@Composable
fun FullscreenChartFrame(title: String, hasCourse: Boolean, plot: @Composable () -> Unit) = Cover(title) { Plot(hasCourse, plot = plot) }

@Composable
private fun Cover(title: String, content: @Composable () -> Unit) {
    val host = LocalContext.current
    DisposableEffect(Unit) {
        val policy = FullscreenChartOrientation.policy(FullscreenChartOrientation.activity(host))
        policy(true)
        onDispose { policy(false) }
    }
    HlZoomTransition(HLZoomTransitionRule.chart)
    HLSheetScaffold(title, size = HLSheetSize.Cover, closeIdentifier = "chartDetail.fullscreen.dismiss", content = content)
}

@Composable
private fun Plot(hasCourse: Boolean, age: String? = null, plot: @Composable () -> Unit) =
    Column(Modifier.fillMaxSize().hlGlassSource().hlScreenBackground().padding(LocalSafeAreaInsets.current).padding(top = HLSpace.sm), Arrangement.spacedBy(HLSpace.sm)) {
        if (age != null) Box(Modifier.padding(horizontal = HLSpace.md)) { StoredStateLine(age) }
        Box(Modifier.fillMaxWidth().weight(1f), Alignment.Center) {
            if (hasCourse) {
                Box(Modifier.fillMaxSize().padding(start = HLSpace.md, end = HLSpace.md, bottom = HLLayout.cardInset)) { plot() }
            } else {
                // Only after another period was chosen in here: the page opens it over a drawn chart.
                HLEmptyState("chart.line.flattrend.xyaxis", localizedString("No measurements in the selected range"), Modifier.testTag("chart.fullscreen.empty"))
            }
        }
    }

object FullscreenChartOrientation {
    /** Lets the phone turn while the chart has the whole screen, and gives the direction back afterwards. */
    fun policy(activity: Activity?): (allowed: Boolean) -> Unit {
        if (activity == null) return {}
        return { allowed -> activity.requestedOrientation = OrientationPolicy.mask(OrientationPolicy.isPad(activity.resources.configuration), allowsLandscape = allowed) }
    }

    fun activity(context: Context): Activity? = generateSequence(context) { (it as? ContextWrapper)?.baseContext }.filterIsInstance<Activity>().firstOrNull()
}

// inlined: apply: policy
// omitted: fullscreenChartCover, opensFullscreenChart, FullscreenChartPresentation, FullscreenChartCardTap, namespace: the cover is a sheet of the page
// inlined: sourceID: HLZoomTransitionRule.chart
// inlined: fullscreenChartTap, fullscreenChartTraits, FullscreenChartTraits, fullScreenChart, FullscreenChartPeriodBar: at the card of each chart, in the page's actions and in the frame
// inlined: HLSpace.sm 1 of 2: the padding on top is the one of the bar
// inlined: timeline_fullchart_open: the action in the header of CustomMetricDetailScreen
// omitted: t_double_tap_to_open_the_chart_full_screen_5090: the screen reader of Android says by itself how an action is started
