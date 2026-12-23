package dev.healthlog.android.screens.charts

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.ClipOp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.healthlog.android.designsystem.HLChartGrid
import dev.healthlog.android.designsystem.HLChartProxy
import dev.healthlog.android.designsystem.HLChartStyle
import dev.healthlog.android.designsystem.HLChartTints
import dev.healthlog.android.designsystem.HLText
import dev.healthlog.android.designsystem.monotonePath
import dev.healthlog.android.models.MetricKind
import dev.healthlog.android.models.SeriesPoint
import kotlin.math.PI
import kotlin.math.sqrt

/**
 * What a chart draws for a metric. One ink for every line; the diastolic one
 * is its light step. Single readings (blood pressure, glucose) are points with
 * straight lines between them, everything else is a smooth line.
 */
object MetricChartContent {
    /** `.symbolSize(20)`: the area of a point, in square points. */
    internal const val symbolSize = 20f

    // omitted: hlTileSymbol, hlSeriesLineWidth: parameters of drawSeries
    // inlined: marks: DrawScope.drawMarks below, Swift Charts has no counterpart
    // omitted: ChartThreshold, clinicalThresholds, ThresholdRule, includeThresholds, id, label: iOS 1.7.0 draws none for any metric, the lines come from the server
    // inlined: BloodPressureMarks, WeightMarks, PulseMarks, GlucoseMarks, BodyTemperatureMarks, SPO2Marks, SingleSeriesMarks: branches of drawMarks
    // omitted: t_time_33b9, t_value_8e37, t_weight_81d2, t_baseline_cc9e, t_systolic_818c, t_diastolic_5901, t_pulse_f7a4, t_blood_glucose_d0e8, t_body_temperature_8e33, t_spo2_fb0a: names of the values for Audio Graphs of iOS; ChartsAccessibility describes the chart
}

/**
 * The series of [kind] and what belongs to it.
 *
 * @param emphasisTint the colour of the first line, null for the ink of the charts
 * @param showsPoints the readings as points, a circle for the systolic and a diamond for the diastolic value
 * @param seriesLineWidth one width for all lines, on a tile
 */
fun DrawScope.drawMarks(
    proxy: HLChartProxy,
    kind: MetricKind,
    points: List<SeriesPoint>,
    emphasisTint: Color? = null,
    showsPoints: Boolean = false,
    seriesLineWidth: Dp? = null,
) {
    // A kind this build cannot name has no unit and no scale.
    if (kind == MetricKind.unknown) return
    val tint = emphasisTint ?: HLChartTints.series
    val first = points.map { Offset(proxy.x(it.at), proxy.y(it.value)) }
    when (kind) {
        MetricKind.bloodPressure -> {
            val second = points.mapNotNull { point -> point.secondary?.let { Offset(proxy.x(point.at), proxy.y(it)) } }
            drawSeries(first, tint, linear = showsPoints, seriesLineWidth, symbol = MetricChartSymbol.circle.takeIf { showsPoints })
            drawSeries(second, HLChartTints.seriesLow, linear = showsPoints, seriesLineWidth, symbol = MetricChartSymbol.diamond.takeIf { showsPoints })
        }
        MetricKind.glucose -> {
            drawSeries(first, tint, linear = showsPoints, seriesLineWidth)
            // A `PointMark`, filled, over the line.
            if (showsPoints) first.forEach { drawCircle(tint, sqrt(MetricChartContent.symbolSize / PI).toFloat().dp.toPx(), it) }
        }
        MetricKind.weight -> {
            drawSeries(first, tint, linear = false, seriesLineWidth)
            personalBaseline(points)?.let { baseline ->
                val y = proxy.y(baseline)
                drawLine(
                    HLText.tertiary, Offset(0f, y), Offset(size.width, y), HLChartGrid.thresholdWidth.toPx(),
                    pathEffect = PathEffect.dashPathEffect(HLChartGrid.thresholdDash.map { it.toPx() }.toFloatArray()),
                )
            }
        }
        else -> drawSeries(first, tint, linear = false, seriesLineWidth)
    }
}

/** `.symbol(_:)` of a line. */
internal enum class MetricChartSymbol {
    circle,
    diamond,
    ;

    /** The outline, half a line inside of the area Swift Charts counts. */
    fun outline(center: Offset, inset: Float, unit: Float): Path = Path().apply {
        when (this@MetricChartSymbol) {
            circle -> {
                val radius = sqrt(MetricChartContent.symbolSize / PI).toFloat() * unit - inset
                addOval(Rect(center, radius))
            }
            diamond -> {
                // Its sides move in by the inset, its corners by the root of two of it.
                val reach = sqrt(MetricChartContent.symbolSize / 2) * unit - inset * sqrt(2f)
                moveTo(center.x, center.y - reach)
                lineTo(center.x + reach, center.y)
                lineTo(center.x, center.y + reach)
                lineTo(center.x - reach, center.y)
                close()
            }
        }
    }
}

/**
 * `LineMark` with its line style. A symbol on the line is a ring as thick as
 * the line, and the line ends at its edge: measured on the picture Swift
 * Charts draws. Line and symbols are one shape, so a pale ink has one tone.
 */
private fun DrawScope.drawSeries(points: List<Offset>, tint: Color, linear: Boolean, width: Dp?, symbol: MetricChartSymbol? = null) {
    if (points.isEmpty()) return
    val path = if (linear) {
        Path().apply {
            moveTo(points[0].x, points[0].y)
            for (point in points.drop(1)) lineTo(point.x, point.y)
        }
    } else {
        monotonePath(points)
    }
    val stroke = (width ?: HLChartStyle.lineWidth).toPx()
    val line = Stroke(stroke, cap = if (width != null) StrokeCap.Round else StrokeCap.Butt, join = if (width != null) StrokeJoin.Round else StrokeJoin.Miter)
    if (symbol == null) {
        drawPath(path, tint, style = line)
        return
    }
    val ring = Stroke(stroke, join = StrokeJoin.Round)
    val holes = Path().apply { for (point in points) addPath(symbol.outline(point, inset = 0f, unit = 1.dp.toPx())) }
    clipPath(holes, ClipOp.Difference) { drawPath(path, tint, style = line) }
    for (point in points) drawPath(symbol.outline(point, inset = stroke / 2, unit = 1.dp.toPx()), tint, style = ring)
}

/** The median of the last 90 days, null under five. The dashed line of the weight. */
fun personalBaseline(points: List<SeriesPoint>): Double? {
    val recent = points.takeLast(90)
    if (recent.size < 5) return null
    val values = recent.map { it.value }.sorted()
    val mid = values.size / 2
    return if (values.size % 2 == 0) (values[mid - 1] + values[mid]) / 2 else values[mid]
}
