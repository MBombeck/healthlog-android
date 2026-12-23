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

/** The layers of a detail chart, the lowest first, so no line crosses a reading. The words of the lines stand above everything. */
enum class MetricChartLayer { bands, references, series }

val MetricChartContent.layerOrder: List<MetricChartLayer>
    get() = listOf(MetricChartLayer.bands, MetricChartLayer.references, MetricChartLayer.series)

/** The marks of a detail chart, with the server's lines and the target below the series. */
fun DrawScope.drawMarks(
    proxy: HLChartProxy,
    kind: MetricKind,
    points: List<SeriesPoint>,
    emphasisTint: Color?,
    references: HLChartReferenceLines,
    bands: List<MetricTargetBand> = emptyList(),
) {
    for (layer in MetricChartContent.layerOrder) {
        when (layer) {
            MetricChartLayer.bands -> for (band in bands) {
                val top = proxy.y(band.upper)
                drawRect(band.fill, Offset(0f, top), Size(size.width, proxy.y(band.lower) - top))
            }
            MetricChartLayer.references -> with(references) { draw(proxy) }
            MetricChartLayer.series -> drawMarks(proxy, kind, points, emphasisTint, showsPoints = kind.showsMeasuredPoints)
        }
    }
}

/** The server's lines, in the unit the chart draws in. */
fun ChartDetailStore.referenceLineMarks(units: UnitPreferences): HLChartReferenceLines =
    HLChartReferenceLines(lines = plotReferenceLines(units), unit = displayUnit(units))

/** "In range", so faint that the readings stay in front. */
val MetricTargetBand.fill: Color
    get() = HLColor.statusOK.opacity(0.10)
// omitted: marks: drawMarks above
