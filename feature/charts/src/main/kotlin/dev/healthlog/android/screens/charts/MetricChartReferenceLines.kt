package dev.healthlog.android.screens.charts

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import dev.healthlog.android.designsystem.HLChartProxy
import dev.healthlog.android.designsystem.HLChartReferenceLines
import dev.healthlog.android.designsystem.HLColor
import dev.healthlog.android.designsystem.opacity
import dev.healthlog.android.models.MetricKind
import dev.healthlog.android.models.SeriesPoint
import dev.healthlog.android.models.UnitPreferences
import dev.healthlog.android.stores.ChartDetailStore
import dev.healthlog.android.stores.plotReferenceLines

// omitted: ReferenceLineMarks, ReferenceLineStyle: other names for HLChartReferenceLines and HLReferenceLineStyle
// The bands, the logarithmic domain and showsMeasuredPoints are in :core, see MetricTargetBand.kt and MetricChartMath.kt.

// omitted: Layer, layerOrder, bands, references, series: the order stands in the two functions below. No line crosses a reading, and the
// words of a line stand under the series too, as Swift Charts draws them (the comment in the Swift file says above).

/** The lowest layer: the target as a pale band. Between it and [drawMarks] stand the words of the lines. */
fun DrawScope.drawBands(proxy: HLChartProxy, bands: List<MetricTargetBand>) {
    for (band in bands) {
        val top = proxy.y(band.upper)
        drawRect(band.fill, Offset(0f, top), Size(size.width, proxy.y(band.lower) - top))
    }
}

/** The marks of a detail chart above its bands: the server's lines, and the series over them. */
fun DrawScope.drawMarks(proxy: HLChartProxy, kind: MetricKind, points: List<SeriesPoint>, emphasisTint: Color?, references: HLChartReferenceLines) {
    with(references) { draw(proxy) }
    drawMarks(proxy, kind, points, emphasisTint, showsPoints = kind.showsMeasuredPoints)
}

/** The server's lines, in the unit the chart draws in. */
fun ChartDetailStore.referenceLineMarks(units: UnitPreferences): HLChartReferenceLines =
    HLChartReferenceLines(lines = plotReferenceLines(units), unit = displayUnit(units))

/** "In range", so faint that the readings stay in front. */
val MetricTargetBand.fill: Color
    get() = HLColor.statusOK.opacity(0.10)
// inlined: marks: drawMarks above
// omitted: t_lower_4e8b, t_upper_ada6: names of the values for Audio Graphs of iOS
