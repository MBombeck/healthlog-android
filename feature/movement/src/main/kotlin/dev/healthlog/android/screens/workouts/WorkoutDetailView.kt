package dev.healthlog.android.screens.workouts

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import dev.healthlog.android.designsystem.Capsule
import dev.healthlog.android.designsystem.Font
import dev.healthlog.android.designsystem.HLCard
import dev.healthlog.android.designsystem.HLChart
import dev.healthlog.android.designsystem.HLChartAX
import dev.healthlog.android.designsystem.HLChartGrid
import dev.healthlog.android.designsystem.HLChartLegend
import dev.healthlog.android.designsystem.HLChartProxy
import dev.healthlog.android.designsystem.HLChartRole
import dev.healthlog.android.designsystem.HLChartScrubber
import dev.healthlog.android.designsystem.HLChartStyle
import dev.healthlog.android.designsystem.HLChartTints
import dev.healthlog.android.designsystem.HLColor
import dev.healthlog.android.designsystem.HLDateFormat
import dev.healthlog.android.designsystem.HLDeleteAction
import dev.healthlog.android.designsystem.HLDeleteMenuItem
import dev.healthlog.android.designsystem.HLFactRow
import dev.healthlog.android.designsystem.HLFormErrorText
import dev.healthlog.android.designsystem.HLLayout
import dev.healthlog.android.designsystem.HLNavigationPage
import dev.healthlog.android.designsystem.HLPage
import dev.healthlog.android.designsystem.HLRadius
import dev.healthlog.android.designsystem.HLScrubCallout
import dev.healthlog.android.designsystem.HLSpace
import dev.healthlog.android.designsystem.HLStatCell
import dev.healthlog.android.designsystem.HLStatGrid
import dev.healthlog.android.designsystem.HLSurface
import dev.healthlog.android.designsystem.HLTabHeaderAction
import dev.healthlog.android.designsystem.HLTabHeaderActions
import dev.healthlog.android.designsystem.HLText
import dev.healthlog.android.designsystem.HLTextRole
import dev.healthlog.android.designsystem.HLTimeFormat
import dev.healthlog.android.designsystem.HLUnit
import dev.healthlog.android.designsystem.HlDeleteConfirmation
import dev.healthlog.android.designsystem.LocalDynamicTypeSize
import dev.healthlog.android.designsystem.RoundedRectangle
import dev.healthlog.android.designsystem.Text
import dev.healthlog.android.designsystem.accessibilityChartDescriptor
import dev.healthlog.android.designsystem.automaticDomain
import dev.healthlog.android.designsystem.chartTicks
import dev.healthlog.android.designsystem.height
import dev.healthlog.android.designsystem.hlChartScrub
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.designsystem.monotonePath
import dev.healthlog.android.designsystem.opacity
import dev.healthlog.android.designsystem.rememberDeleteMenuEntry
import dev.healthlog.android.models.AccountAccess
import dev.healthlog.android.models.AccountRecordKind
import dev.healthlog.android.models.ServerFeatureKey
import dev.healthlog.android.models.ServerFeatureKeys
import dev.healthlog.android.models.WorkoutListEntryDTO
import dev.healthlog.android.models.WorkoutRouteDTO
import dev.healthlog.android.stores.SourcePriorityRow
import dev.healthlog.android.stores.WorkoutHRCurve
import dev.healthlog.android.stores.WorkoutsStore
import dev.healthlog.android.util.UserDefaults
import dev.healthlog.android.util.localized
import dev.healthlog.android.util.observed
import dev.healthlog.android.util.rounded
import java.time.Instant
import kotlin.math.cos

/** One workout: how long it took, its figures, what the watch made of it, the zones and the curve of the heart rate, the kilometres and the way. What a workout does not have is left out. */
@Composable
fun WorkoutDetailView(
    store: WorkoutsStore,
    workout: WorkoutListEntryDTO,
    /** Whose record is on screen. */
    access: AccountAccess?,
    onBack: () -> Unit,
) {
    LaunchedEffect(workout.id) { store.loadDetail(workout.id) }
    // The row stands from the first moment, the answer of the server adds to it.
    val resolved = store.detail?.takeIf { it.id == workout.id } ?: workout
    HlDeleteConfirmation {
        HLNavigationPage(onBack, title = WorkoutFormatter.sportTitle(resolved.sportType), actions = deleteActions(store, resolved, access, onBack)) {
            HLPage {
                HeroCard(resolved)
                val cells = WorkoutDetailView.figureCells(resolved)
                if (cells.isNotEmpty()) HLStatGrid(cells, minimumCellWidth = HLLayout.statCellWideMinWidth)
                PerformanceSection(resolved)
                HRZoneSection(resolved)
                HRChartSection(store.hrCurve(workout.id), resolved)
                SplitsSection(resolved)
                SportContextSection(resolved)
                RouteMapSection(resolved)
                SourceCard(resolved)
                store.deleteError?.let { HLFormErrorText(it) }
            }
        }
    }
}

object WorkoutDetailView {
    /** In the order they are read. A missing value and a zero have no cell; the climb of the metadata stands in for a missing elevation, never beside it. */
    fun figureCells(workout: WorkoutListEntryDTO): List<HLStatCell> {
        fun cell(label: String, value: Double?, unit: HLUnit, fractionDigits: IntRange = 0..0) =
            if (value == null || value <= 0) null else HLStatCell(localized(label), value, unit, fractionDigits)
        val distance = workout.distanceM?.let { WorkoutFormatter.distanceReading(it) }
        return listOfNotNull(
            cell("Distance", distance?.value, distance?.unit ?: HLUnit.Plain, distance?.fractionDigits ?: 0..0),
            cell("workout.stat.calories", workout.activeEnergyKcal, HLUnit.Kilocalories),
            cell("workout.stat.avgHeartRate", workout.avgHr, HLUnit.BeatsPerMinute),
            cell("workout.stat.maxHeartRate", workout.maxHr, HLUnit.BeatsPerMinute),
            cell("Steps", workout.stepCount?.toDouble(), HLUnit.Plain),
            cell("Höhenmeter", workout.elevationM?.takeIf { it > 0 } ?: workout.metadata?.altitudeGainMeter, HLUnit.Meters),
            cell("Strain", strain(workout.performance, workout.metadata), HLUnit.Plain, 1..1),
            cell("Aufgezeichnet", normalizedPercent(workout.metadata?.percentRecorded), HLUnit.Percent),
        )
    }

    /** Some providers send a share of 1, others of 100. */
    fun normalizedPercent(raw: Double?): Double? = raw?.takeIf { it > 0 }?.let { if (it <= 1) it * 100 else it }

    /** Over every reading of the curve, not over the thinned one that is drawn. */
    fun hrAccessibilityLabel(curve: WorkoutHRCurve): String =
        if (curve.samples.isEmpty()) localized("workout.hr.a11y.unavailable")
        else localized("workout.hr.a11y.summary %lld %lld %lld", curve.samples.size, curve.minimumBPM.rounded().toInt(), curve.maximumBPM.rounded().toInt())

    /** GeoJSON says the longitude first. Whatever is no line has no way to show. */
    fun routeCoordinates(from: WorkoutRouteDTO?): List<RouteMap.Coordinate>? {
        if (from == null || !from.geometry.type.equals("linestring", ignoreCase = true)) return null
        return from.geometry.coordinates.filter { it.size >= 2 }.map { RouteMap.Coordinate(latitude = it[1], longitude = it[0]) }.ifEmpty { null }
    }

    fun routeAccessibilityLabel(count: Int): String = localized("workouts.detail.route.a11y %lld", count)

    fun sourceLabel(raw: String): String = SourcePriorityRow.localizedLabel(forSource = raw)
}

@Composable
private fun HeroCard(workout: WorkoutListEntryDTO) = HLCard {
    Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(HLSpace.xxs)) {
        WorkoutFormatter.duration(workout.durationSec)?.let { duration ->
            val spoken = localizedString("Dauer %@", duration)
            Text(duration, HLTextRole.heroValue, Modifier.testTag("workout.duration").semantics { contentDescription = spoken })
        }
        workout.startedAt?.let { Text(HLDateFormat.dateTime(it, style = HLDateFormat.Style.complete), HLTextRole.pageSubtitle) }
    }
}

@Composable
private fun HRChartSection(curve: WorkoutHRCurve?, workout: WorkoutListEntryDTO) {
    if (curve == null || curve.samples.isEmpty()) return
    val spoken = WorkoutDetailView.hrAccessibilityLabel(curve)
    HLCard(localizedString("Heart rate"), Modifier.testTag("workout.hr")) {
        HRChart(curve, avg = workout.avgHr, max = workout.maxHr, modifier = Modifier.semantics { contentDescription = spoken })
    }
}

@Composable
private fun RouteMapSection(workout: WorkoutListEntryDTO) {
    val coordinates = remember(workout.route) { WorkoutDetailView.routeCoordinates(workout.route) }?.takeIf { it.size >= 2 } ?: return
    val spoken = WorkoutDetailView.routeAccessibilityLabel(coordinates.size)
    HLCard(localizedString("Distance"), Modifier.testTag("workout.route")) {
        Column(verticalArrangement = Arrangement.spacedBy(HLSpace.sm)) {
            RouteMap(coordinates, Modifier.semantics { contentDescription = spoken })
            HLChartLegend(
                listOf(
                    HLChartLegend.Item(HLChartLegend.Mark.Point(HLColor.statusOK), localizedString("workout.route.start")),
                    HLChartLegend.Item(HLChartLegend.Mark.Point(HLColor.statusBad), localizedString("workout.route.finish")),
                ),
            )
        }
    }
}

// MARK: - Delete

/** For a workout of any source, on the person's own record and on a server that deletes one of any source. The question says that a workout of Apple Health stays there. */
@Composable
private fun deleteActions(store: WorkoutsStore, workout: WorkoutListEntryDTO, access: AccountAccess?, dismiss: () -> Unit): HLTabHeaderActions {
    if (!WorkoutDeletePolicy.isOffered(access, ServerFeatureKeys.observed.value)) return HLTabHeaderActions.none
    val action = HLDeleteAction.confirmed(localizedString("workouts.delete.title"), message = localizedString(WorkoutDeletePolicy.messageKey(workout.source))) {
        if (store.delete(workout.id)) dismiss()
    }
    val entry = rememberDeleteMenuEntry(action)
    return HLTabHeaderActions(HLTabHeaderAction.more(identifier = "workouts.detail.menu") { HLDeleteMenuItem(entry) })
}

@Composable
private fun SourceCard(workout: WorkoutListEntryDTO) = HLCard(localizedString("workouts.detail.source.title")) {
    HLFactRow(localizedString("Data source"), WorkoutDetailView.sourceLabel(workout.source))
}

// MARK: - HR chart

object HRChart {
    /** Every sample is drawn over the clock it was taken at. */
    internal fun summary(sampleCount: Int, avg: Double?): String = when {
        sampleCount == 0 -> localized("No heart rate data")
        avg != null && avg > 0 -> localized("workout.hr.chart.summary %lld %lld", sampleCount, avg.rounded().toInt())
        else -> localized("%lld heart rate values", sampleCount)
    }
}

/** The curve of one workout, with its mean and its highest value as dashed lines. */
@Composable
fun HRChart(curve: WorkoutHRCurve, avg: Double?, max: Double?, modifier: Modifier = Modifier) {
    val samples = curve.plotted
    var selectedDate: Instant? by remember { mutableStateOf(null) }
    val selected = selectedDate?.let { date -> HLChartScrubber.nearest(date, samples) { it.timestamp } }
    val domain = automaticDomain(samples.map { it.bpm } + listOfNotNull(avg, max))
    val mean = avg?.takeIf { it > 0 }
    HLChart(
        dates = samples.first().timestamp..samples.last().timestamp,
        domain = domain,
        ticks = chartTicks(domain, null, LocalDynamicTypeSize.current),
        unit = localizedString("bpm"),
        modifier = modifier.accessibilityChartDescriptor(chartDescriptor(curve, avg)),
        height = HLChartStyle.height(HLChartRole.side),
        overlay = { proxy ->
            val announcement = { date: Instant ->
                HLChartScrubber.nearest(date, samples) { it.timestamp }?.let { "${clock(it.timestamp)}: ${it.bpm.rounded().toInt()} ${localized("bpm")}" }
            }
            Box(Modifier.fillMaxSize().hlChartScrub(selectedDate, proxy, { selectedDate = it }, announcement)) {
                if (mean != null) MeanLabel(proxy, mean)
                if (selected != null) {
                    with(HLChartScrubber) {
                        HLScrubCallout(clock(selected.timestamp), "${selected.bpm.rounded().toInt()}", Modifier.align(Alignment.TopStart).overSelection(proxy, selected.timestamp), unit = "bpm")
                    }
                }
            }
        },
    ) { proxy ->
        fun rule(value: Double, tint: Color) = drawLine(
            tint, Offset(0f, proxy.y(value)), Offset(size.width, proxy.y(value)), HLChartGrid.thresholdWidth.toPx(),
            pathEffect = PathEffect.dashPathEffect(HLChartGrid.thresholdDash.map { it.toPx() }.toFloatArray()),
        )
        drawPath(
            monotonePath(samples.map { Offset(proxy.x(it.timestamp), proxy.y(it.bpm)) }), HLChartTints.series,
            style = Stroke(HLChartStyle.lineWidth.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round),
        )
        if (mean != null) rule(mean, HLChartTints.seriesLow)
        if (max != null && max > 0) rule(max, HLColor.statusWarn.opacity(0.6))
        if (selected != null) with(HLChartScrubber) { drawSelection(proxy, selected.timestamp, selected.bpm) }
    }
}

/** Over its line at the trailing edge, on the surface of the card and before the curve. iOS sets it behind the end of the line, where it runs out of the card. */
@Composable
private fun BoxScope.MeanLabel(proxy: HLChartProxy, mean: Double) = Text(
    "Ø ${mean.rounded().toInt()}",
    Modifier
        .align(Alignment.TopEnd)
        .layout { measurable, constraints ->
            val text = measurable.measure(constraints)
            layout(text.width, text.height) { text.place(0, (proxy.y(mean) - text.height - HLSpace.xxs.toPx()).toInt().coerceAtLeast(0)) }
        }
        .clearAndSetSemantics {}
        .background(HLSurface.secondary, Capsule)
        .padding(horizontal = HLSpace.xxs),
    Font.hlCaption.monospacedDigit(),
    HLText.tertiary,
    lineLimit = 1,
)

private fun clock(date: Instant): String = HLTimeFormat.time(date, UserDefaults.standard)

private fun chartDescriptor(curve: WorkoutHRCurve, avg: Double?) = HLChartAX.singleSeries(
    title = localized("Heart rate"),
    summary = HRChart.summary(curve.samples.size, avg),
    xAxisTitle = localized("Time"),
    yAxisTitle = localized("bpm"),
    seriesName = localized("Heart rate"),
    points = curve.plotted.mapIndexed { index, sample -> HLChartAX.Point(index.toDouble(), sample.bpm, clock(sample.timestamp)) },
    yValueLabel = { "${it.rounded().toInt()} bpm" },
)

// MARK: - Route map

object RouteMap {
    data class Coordinate(val latitude: Double, val longitude: Double)

    /** The part of the earth that is shown. */
    data class Region(val center: Coordinate, val latitudeDelta: Double, val longitudeDelta: Double)

    /** Everything passed, with a fifth of it as a margin on each side, and never less than a street. */
    fun fittedRegion(`for`: List<Coordinate>): Region {
        if (`for`.isEmpty()) return Region(Coordinate(0.0, 0.0), 0.01, 0.01)
        val south = `for`.minOf { it.latitude }
        val north = `for`.maxOf { it.latitude }
        val west = `for`.minOf { it.longitude }
        val east = `for`.maxOf { it.longitude }
        return Region(Coordinate((south + north) / 2, (west + east) / 2), maxOf((north - south) * 1.4, 0.002), maxOf((east - west) * 1.4, 0.002))
    }

    /** Where a point stands in a picture of [size], in the true proportions: a degree of longitude grows shorter towards the poles. */
    internal fun place(coordinate: Coordinate, region: Region, size: Size): Offset {
        val shortening = cos(Math.toRadians(region.center.latitude)).coerceAtLeast(0.01)
        val scale = minOf(size.width / (region.longitudeDelta * shortening), size.height / region.latitudeDelta)
        return Offset(
            (size.width / 2 + (coordinate.longitude - region.center.longitude) * shortening * scale).toFloat(),
            (size.height / 2 - (coordinate.latitude - region.center.latitude) * scale).toFloat(),
        )
    }
}

/** The way as it was walked, north up, with its start and its finish. */
@Composable
fun RouteMap(coordinates: List<RouteMap.Coordinate>, modifier: Modifier = Modifier) {
    val region = remember(coordinates) { RouteMap.fittedRegion(coordinates) }
    val line = HLChartTints.series
    val ground = HLSurface.tertiary
    val (start, finish) = HLColor.statusOK to HLColor.statusBad
    Canvas(modifier.fillMaxWidth().height(HLChartStyle.height(HLChartRole.side)).clip(RoundedRectangle(HLRadius.md)).background(ground)) {
        val places = coordinates.map { RouteMap.place(it, region, size) }
        val path = Path().apply {
            moveTo(places.first().x, places.first().y)
            for (place in places.drop(1)) lineTo(place.x, place.y)
        }
        drawPath(path, line, style = Stroke(4.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
        // The finish of a round lies on its start: the smaller point leaves both to be seen.
        for ((place, tint, radius) in listOf(Triple(places.first(), start, 8.dp), Triple(places.last(), finish, 5.dp))) {
            drawCircle(ground, (radius + 2.dp).toPx(), place)
            drawCircle(tint, radius.toPx(), place)
        }
    }
}

// MARK: - Delete policy

object WorkoutDeletePolicy {
    /** The owner on their own record, on a server that deletes a workout of any source and keeps a later sync from bringing it back. */
    fun isOffered(access: AccountAccess?, featureKeys: String?): Boolean {
        val shown = access ?: AccountAccess.ownerOnly
        return ServerFeatureKeys.isOpen(ServerFeatureKey.workoutsDeleteAnySource, stored = featureKeys) && shown.active == null && shown.recordKind == AccountRecordKind.self
    }

    fun messageKey(source: String): String = if (source == "APPLE_HEALTH") "workouts.delete.message.appleHealth" else "workouts.delete.message"
}

// omitted: minimumServerVersion: the server lists the key `workouts.delete-any-source`, so the number of its version is not asked
// omitted: isDetailColumn: a workout is a page of its own here, and deleting it goes back to the list
// omitted: workout_route_start flag.fill, flag.checkered, camera, Marker, Map, MapPolyline: MapLibre is meant to draw the map, and needs a server for its tiles, which learns where the person was; none is chosen yet. Until then the way is drawn alone, with a point at both ends and their words under it
// omitted: series, count: names of the marks for Audio Graphs of iOS; the chart speaks its own description
// inlined: heroCard, figures, hrChartSection, routeMapSection, sourceCard, accountAccess, makeAXDescriptor: the functions above
// omitted: appleZones: see WorkoutDetailView+Zones
// inlined: hlSubpageTitle: HLNavigationPage
// omitted: t_hr_15e6, t_average_b38a, t_max_a1a5: names of the marks for Audio Graphs of iOS; the chart speaks its own description
