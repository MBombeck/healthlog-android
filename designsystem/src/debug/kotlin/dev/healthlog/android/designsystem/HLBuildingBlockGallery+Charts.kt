package dev.healthlog.android.designsystem

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.drawscope.Stroke
import dev.healthlog.android.util.addingTimeInterval
import java.time.Instant
import kotlin.math.sin

/** The chart, header and glass blocks. */
object HLChartBlocksGallery {
    const val readyIdentifier = "chartBlocks.ready"
    const val infoIdentifier = "chartBlocks.info"
    // omitted: launchArgument, endIdentifier: a page of HLBuildingBlockGallery has them

    data class Point(val at: Instant, val value: Double)

    /** Thirty days of a resting pulse, fixed so the picture never changes. */
    val points: List<Point> = (0 until 30).map { day ->
        val wave = sin(day / 3.0) * 4
        Point(Instant.ofEpochSecond(1_793_000_000).addingTimeInterval(day * 86400.0), 57 + wave + day % 3)
    }

    /** A name from data, shown as it is. */
    const val markerName = "Ferritin"

    val info: HLInfoContent
        get() = HLInfoContent(
            title = "Ruhepuls",
            identifier = "chartBlocks.info.sheet",
            about = "Der Ruhepuls ist dein Puls in völliger Ruhe, am besten morgens vor dem Aufstehen gemessen.",
            sections = listOf(
                HLInfoContent.Section(
                    title = "So liest du das Diagramm",
                    paragraphs = listOf("Halte den Finger auf dem Diagramm und zieh ihn zur Seite, um jeden Wert zu lesen."),
                ),
            ),
        )
}
// omitted: Sections, chartBlockSections: chartHeader and chartCard below

@Composable
internal fun chartHeader() {
    HLTabHeader(
        "Ruhepuls",
        subtitle = "Letzte 30 Tage",
        titleIdentifier = HLChartBlocksGallery.readyIdentifier,
        actions = HLTabHeaderActions(
            HLTabHeaderAction.coach {},
            HLTabHeaderAction.info(HLChartBlocksGallery.info, identifier = HLChartBlocksGallery.infoIdentifier),
            HLTabHeaderAction.settings("Zielbereich anpassen") {},
        ),
    )
    HLSectionHeader("Vier Aktionen: Mehr fasst die inneren")
    HLTabHeader(
        "Medikamente",
        actions = HLTabHeaderActions(
            HLTabHeaderAction.add("Medikament hinzufügen") {},
            HLTabHeaderAction.info(HLChartBlocksGallery.info, identifier = "chartBlocks.info.four"),
            HLTabHeaderAction.settings("Zielbereich anpassen") {},
            HLTabHeaderAction.coach {},
        ),
    )
    HLSectionHeader("Gepushte Seite: keine Aktionen")
    HLTabHeader(HLChartBlocksGallery.markerName)
    HLSectionHeader("Statistik")
    HLStatGrid(
        listOf(HLStatCell("Min", "52", "bpm"), HLStatCell("Ø", "58,4", "bpm"), HLStatCell("Max", "66", "bpm"), HLStatCell("Median", "58", "bpm")),
    )
}

@Composable
internal fun chartCard() {
    val points = HLChartBlocksGallery.points
    var selectedDate by remember { mutableStateOf<Instant?>(points[19].at) }
    var dismissed by remember { mutableStateOf(false) }
    var range by remember { mutableStateOf(HLTimeRange.standard) }
    HLSectionHeader("Zeitraum, abgetastet, mit Zielbereich")
    HLRangePicker(HLTimeRange.entries, range, { range = it })
    HLCard {
        val band = HLChartReferenceLines.band(lower = 50.0, upper = 60.0, unit = "bpm", label = "Zielbereich")
        HLChart(
            dates = points.first().at..points.last().at,
            domain = 44.0..70.0,
            ticks = listOf(50.0, 60.0, 70.0),
            unit = "bpm",
            overlay = { proxy ->
                val selected = selectedDate?.let { HLChartScrubber.nearest(it, points) { point -> point.at } }
                Box(Modifier.fillMaxSize().hlChartScrub(selectedDate, proxy, { selectedDate = it })) {
                    with(band) { Labels(proxy) }
                    if (selected != null) {
                        with(HLChartScrubber) {
                            HLScrubCallout(
                                HLDateFormat.dayMonth(selected.at),
                                HLValueFormat.number(selected.value, fractionDigits = 0..0),
                                Modifier.align(Alignment.TopStart).overSelection(proxy, selected.at),
                                unit = "bpm",
                            )
                        }
                    }
                }
            },
        ) { proxy ->
            drawPath(
                monotonePath(points.map { Offset(proxy.x(it.at), proxy.y(it.value)) }),
                HLChartTints.series,
                style = Stroke(HLChartStyle.lineWidth.toPx()),
            )
            with(band) { draw(proxy) }
            val selected = selectedDate?.let { HLChartScrubber.nearest(it, points) { point -> point.at } }
            if (selected != null) with(HLChartScrubber) { drawSelection(proxy, selected.at, selected.value) }
        }
    }
    if (!dismissed) {
        HLCard("Hinweis zum Wegklicken", trailing = { HLDismissButton { dismissed = true } }) {
            Text("Eine Karte mit einem Kreuz.", font = Font.hlBody, foregroundStyle = HLText.primary)
        }
    }
    HLSectionHeader("Auf Glas")
    HLFloatingPeriodControl(HLTimeRange.entries, range, { range = it })
}
