package dev.healthlog.android.screens.charts

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import dev.healthlog.android.designsystem.HLChart
import dev.healthlog.android.designsystem.HLChartProxy
import dev.healthlog.android.designsystem.HLChartReferenceLines
import dev.healthlog.android.designsystem.HLChartScrubber
import dev.healthlog.android.designsystem.HLColor
import dev.healthlog.android.designsystem.HLScrubCallout
import dev.healthlog.android.designsystem.HLSurface
import dev.healthlog.android.designsystem.LocalDynamicTypeSize
import dev.healthlog.android.designsystem.chartTicks
import dev.healthlog.android.models.MetricKind
import dev.healthlog.android.models.SeriesPoint
import dev.healthlog.android.models.SeriesReferenceLine
import dev.healthlog.android.testing.capture.CaptureVariant
import dev.healthlog.android.testing.capture.ScreenCapture
import java.io.File
import java.time.Duration
import java.time.Instant
import kotlin.math.abs
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.double
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertTrue
import org.junit.Test

/** The charts `port/vectors/charts.swift` draws with the iOS source, with the same readings and the same size, to lay side by side. */
class BloodPressureChartCapture(private val variant: CaptureVariant) : ScreenCapture(variant) {
    private val systolic = listOf(120, 118, 118, 120, 123, 125, 126, 125, 122, 120, 118, 118, 121, 123, 125, 126, 124, 121, 119, 118, 119, 122, 125, 126, 125, 122, 120, 118, 119, 122)
    private val diastolic = listOf(75, 77, 80, 81, 79, 76, 75, 78, 81, 81, 78, 76, 75, 77, 80, 81, 79, 76, 75, 78, 81, 81, 78, 76, 75, 77, 80, 81, 79, 76)

    private fun points(count: Int, step: Duration): List<SeriesPoint> = (0 until count).map { index ->
        val at = MOMENT.minus(step.multipliedBy(count - 1L - index)).minusSeconds(7200)
        SeriesPoint("p$index", at, systolic[index].toDouble(), diastolic[index].toDouble())
    }

    private fun line(value: Double, kind: SeriesReferenceLine.Kind, source: SeriesReferenceLine.Source, secondary: Boolean, label: String) =
        SeriesReferenceLine(value, kind, source, if (secondary) SeriesReferenceLine.AppliesTo.secondary else SeriesReferenceLine.AppliesTo.`value`, "", label)

    private val clinical = listOf(
        line(140.0, SeriesReferenceLine.Kind.upper, SeriesReferenceLine.Source.clinical, false, "Obergrenze"),
        line(90.0, SeriesReferenceLine.Kind.upper, SeriesReferenceLine.Source.clinical, true, ""),
    )
    private val personal = listOf(
        line(120.0, SeriesReferenceLine.Kind.lower, SeriesReferenceLine.Source.personal, false, "Ziel unten"),
        line(129.0, SeriesReferenceLine.Kind.upper, SeriesReferenceLine.Source.personal, false, "Ziel oben"),
        line(70.0, SeriesReferenceLine.Kind.lower, SeriesReferenceLine.Source.personal, true, "Ziel unten"),
        line(79.0, SeriesReferenceLine.Kind.upper, SeriesReferenceLine.Source.personal, true, "Ziel oben"),
    )

    @Composable
    private fun chart(days: Long, points: List<SeriesPoint>, lines: List<SeriesReferenceLine>, selected: Instant?, onPlot: (HLChartProxy, Float) -> Unit = { _, _ -> }) {
        val density = LocalDensity.current.density
        val references = HLChartReferenceLines(lines, "mmHg")
        val point = selected?.let { date -> HLChartScrubber.nearest(date, points) { it.at } }
        Box(Modifier.width(338.dp).background(HLSurface.secondary)) {
            HLChart(
                dates = MOMENT.minus(Duration.ofDays(days))..MOMENT,
                domain = 60.0..160.0,
                ticks = chartTicks(60.0..160.0, 20.0, LocalDynamicTypeSize.current),
                unit = "mmHg",
                behind = { proxy -> drawBands(proxy, MetricTargetBand.bands(from = lines)) },
                underlay = { proxy -> with(references) { Labels(proxy) } },
                overlay = { proxy ->
                    onPlot(proxy, density)
                    Box(Modifier.fillMaxSize()) {
                        if (point != null) {
                            with(HLChartScrubber) {
                                HLScrubCallout(
                                    "Mo., 16. Nov., 08:41", "${point.value.toInt()}/${point.secondary?.toInt()}",
                                    Modifier.align(Alignment.TopStart).overSelection(proxy, point.at), unit = "mmHg",
                                )
                            }
                        }
                    }
                },
            ) { proxy ->
                drawMarks(proxy, MetricKind.bloodPressure, points, HLColor.inkGraphite, references)
                if (point != null) with(HLChartScrubber) { drawSelection(proxy, point.at, point.value, point.secondary) }
            }
        }
    }

    @Test
    fun `beside the charts of iOS`() {
        val month = points(30, Duration.ofDays(1))
        var plot = emptyList<Float>()
        capture("blood-pressure-chart") {
            Column(Modifier.fillMaxSize().background(HLSurface.primary).padding(start = 32.dp, top = 62.dp), Arrangement.spacedBy(12.dp)) {
                chart(29, month, clinical, null) { proxy, density -> plot = listOf(proxy.origin.x, proxy.origin.y, proxy.size.width, proxy.size.height).map { it / density } }
                chart(29, month, personal, MOMENT.minus(Duration.ofDays(14)))
                chart(29, month, clinical, MOMENT)
            }
        }
        if (variant != CaptureVariant.germanLight) return
        val ios = Json.parseToJsonElement(File(System.getProperty("healthlog.vectors"), "chart-ticks.json").readText()).jsonObject.getValue("plot").jsonObject
        val expected = listOf("leading", "top", "width", "height").map { ios.getValue(it).jsonPrimitive.double }
        assertTrue("iOS $expected, here $plot", expected.zip(plot).all { (a, b) -> abs(a - b) <= 2 })
    }
}
