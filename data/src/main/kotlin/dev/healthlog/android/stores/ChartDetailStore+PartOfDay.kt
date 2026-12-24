package dev.healthlog.android.stores

import dev.healthlog.android.models.BloodPressureTimeOfDay
import dev.healthlog.android.models.MeasurementSeries
import dev.healthlog.android.models.MetricKind
import dev.healthlog.android.models.SeriesPoint
import dev.healthlog.android.models.UnitPreferences
import dev.healthlog.android.repositories.PartOfDayNotNarrowed
import dev.healthlog.android.repositories.bloodPressureDailySeries
import dev.healthlog.android.screens.charts.MetricChartMath
import dev.healthlog.android.util.Calendar
import dev.healthlog.android.util.HLClock
import dev.healthlog.android.util.HLError
import dev.healthlog.android.util.localized
import java.time.Instant
import kotlinx.coroutines.CancellationException

/** The blood pressure chart of the mornings, middays or evenings. A struct that changes in Swift. */
data class PartOfDayChart(
    /** Null: the whole day. */
    val part: BloodPressureTimeOfDay.Part? = null,
    val phase: Phase = Phase.idle,
    /** Stays up, dimmed, while the next one is read. */
    val series: MeasurementSeries? = null,
    internal val seriesKey: Key? = null,
    /** When [series] was read. */
    internal val readAt: Instant? = null,
    /** The server cannot do it. The choice goes for this visit. */
    val isUnsupported: Boolean = false,
) {
    enum class Phase { idle, loading, loaded, failed }

    data class Key(val part: BloodPressureTimeOfDay.Part, val days: Int)
}

/** The part the chart draws, null for the whole day. */
val ChartDetailStore.activePartOfDay: BloodPressureTimeOfDay.Part?
    get() = partOfDayChart.part.takeIf { ChartDetailStore.partOfDayApplies(kind, range) && !partOfDayChart.isUnsupported }

fun ChartDetailStore.Companion.partOfDayApplies(kind: MetricKind, range: ChartDetailRange): Boolean =
    kind == MetricKind.bloodPressure && range != ChartDetailRange.day

fun ChartDetailStore.choosePartOfDay(part: BloodPressureTimeOfDay.Part?) {
    if (part == partOfDayChart.part) return
    partOfDayChart = partOfDayChart.copy(part = part, phase = if (part == null) PartOfDayChart.Phase.idle else partOfDayChart.phase)
}

/** When the part or the range moved on meanwhile, the next read says what happened. */
suspend fun ChartDetailStore.loadPartOfDay(now: Instant = HLClock.now(), calendar: Calendar = Calendar.current) {
    val key = PartOfDayChart.Key(part = activePartOfDay ?: return, days = range.rawValue)
    partOfDayChart = partOfDayChart.copy(phase = PartOfDayChart.Phase.loading)
    val (from, to) = ChartDetailStore.partOfDayWindow(days = key.days, now = now, calendar = calendar)
    fun isStillAsked(): Boolean = activePartOfDay == key.part && range.rawValue == key.days
    try {
        val points = measurementsRepo.bloodPressureDailySeries(part = key.part, from = from, to = to)
        if (!isStillAsked()) return
        partOfDayChart = partOfDayChart.copy(
            series = MeasurementSeries(kind = MetricKind.bloodPressure, points = points, stats = MetricChartMath.statsFor(points)),
            seriesKey = key,
            readAt = now,
            phase = PartOfDayChart.Phase.loaded,
        )
    } catch (cancellation: CancellationException) {
        throw cancellation
    } catch (_: PartOfDayNotNarrowed) {
        partOfDayChart = partOfDayChart.copy(isUnsupported = true, part = null, phase = PartOfDayChart.Phase.idle)
    } catch (failure: Exception) {
        if (failure is HLError.Canceled || !isStillAsked()) return
        partOfDayChart = partOfDayChart.copy(phase = PartOfDayChart.Phase.failed)
    }
}

/** That many days up to now, from the midnight of the first. */
internal fun ChartDetailStore.Companion.partOfDayWindow(days: Int, now: Instant, calendar: Calendar): Pair<Instant, Instant> =
    calendar.startOfDay(calendar.dateByAddingDays(-(maxOf(days, 1) - 1), to = now)) to now

// MARK: - What the chart card draws

val ChartDetailStore.chartCardSeries: MeasurementSeries?
    get() = if (activePartOfDay == null) displaySeries else partOfDayChart.series

val ChartDetailStore.chartCardPoints: List<SeriesPoint>
    get() = if (activePartOfDay == null) chartPoints else partOfDayChart.series?.points.orEmpty()

val ChartDetailStore.chartCardIsLoading: Boolean
    get() = isLoading || (activePartOfDay != null && partOfDayChart.phase == PartOfDayChart.Phase.loading)

val ChartDetailStore.chartCardHasError: Boolean
    get() = error != null || (activePartOfDay != null && partOfDayChart.phase == PartOfDayChart.Phase.failed)

fun ChartDetailStore.chartCardAccessibilitySeries(units: UnitPreferences): MeasurementSeries {
    if (activePartOfDay == null) return accessibilitySeries(units)
    val plotted = plotPoints(chartCardPoints, units)
    return MeasurementSeries(kind = kind, points = plotted, stats = MetricChartMath.statsFor(plotted))
}

/** "Time of day: Morning, 04:00 to 11:59" */
fun ChartDetailStore.Companion.partOfDayCaption(part: BloodPressureTimeOfDay.Part): String =
    localized("chart.partOfDay.caption %@ %@", partOfDayName(part), partOfDayHours(part))

/** Swift: `BloodPressureTimeOfDaySection.name`. */
fun ChartDetailStore.Companion.partOfDayName(part: BloodPressureTimeOfDay.Part): String = when (part) {
    BloodPressureTimeOfDay.Part.morning -> localized("insights.bpTimeOfDay.part.morning")
    BloodPressureTimeOfDay.Part.midday -> localized("insights.bpTimeOfDay.part.midday")
    BloodPressureTimeOfDay.Part.evening -> localized("insights.bpTimeOfDay.part.evening")
}

/** As the server cuts them. */
fun ChartDetailStore.Companion.partOfDayHours(part: BloodPressureTimeOfDay.Part): String {
    val (start, end) = when (part) {
        BloodPressureTimeOfDay.Part.morning -> "04:00" to "11:59"
        BloodPressureTimeOfDay.Part.midday -> "12:00" to "17:59"
        BloodPressureTimeOfDay.Part.evening -> "18:00" to "03:59"
    }
    return localized("insights.bpTimeOfDay.hours %@ %@", start, end)
}
