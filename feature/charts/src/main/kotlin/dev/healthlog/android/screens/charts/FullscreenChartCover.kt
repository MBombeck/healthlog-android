package dev.healthlog.android.screens.charts

import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import dev.healthlog.android.designsystem.HLColor
import dev.healthlog.android.models.ChartContext
import dev.healthlog.android.models.MetricKind
import dev.healthlog.android.models.UnitPreferences
import dev.healthlog.android.models.displayName
import dev.healthlog.android.stores.ChartDetailRange
import dev.healthlog.android.stores.ChartDetailStore
import dev.healthlog.android.stores.chartAgeCaption
import dev.healthlog.android.stores.chartCardPoints
import java.time.Instant

/** The chart alone on the screen, with the period under it. It shares the store of the page, so the period stays when it closes. */
@Composable
fun FullscreenChartCover(
    kind: MetricKind,
    store: ChartDetailStore,
    settingsUnits: UnitPreferences,
    selectedDate: Instant?,
    onSelect: (Instant?) -> Unit,
    context: ChartContext? = null,
) = FullscreenChartFrame(kind.displayName, ChartDetailRange.entries, store.range, { store.range = it }, hasCourse = store.chartCardPoints.size >= 2, age = store.chartAgeCaption()) {
    BoxWithConstraints(Modifier.fillMaxSize()) {
        MetricChart(kind, store, store.effectiveUnits(settingsUnits), selectedDate, onSelect, context, HLColor.inkGraphite, height = maxHeight)
    }
}

// inlined: chart, contextContent, yDomain, snappy 0.35, hlAnimation, hlChartScrub, hlChartAxes: the card and this page draw the same MetricChart, which holds all of it
// inlined: emptyState, applyOrientationPolicy: FullscreenChartFrame
// omitted: FullscreenChartDescriptor, makeChartDescriptor, updateChartDescriptor: a wrapper UIKit asks for
// inlined: allowsLandscape: FullscreenChartFrame asks FullscreenChartOrientation itself
