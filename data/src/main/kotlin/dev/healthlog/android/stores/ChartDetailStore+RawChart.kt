package dev.healthlog.android.stores

import dev.healthlog.android.models.Measurement
import dev.healthlog.android.models.MeasurementSeries
import dev.healthlog.android.models.SeriesPoint
import java.time.Instant

/** An empty series is no proof against readings the list holds. */
fun ChartDetailStore.Companion.chartPoints(series: MeasurementSeries?, recent: List<Measurement>): List<SeriesPoint> {
    val points = series?.points
    if (!points.isNullOrEmpty()) return points
    return recent.sortedBy { it.recordedAt }.map { SeriesPoint(id = it.id, at = it.recordedAt, value = it.value.primaryComponent) }
}

/** A full page that ends inside the range: there may be older readings. */
fun ChartDetailStore.Companion.recentPageIsCut(recent: List<Measurement>, limit: Int, cutoff: Instant): Boolean {
    if (limit <= 0 || recent.size < limit) return false
    return recent.minOf { it.recordedAt } > cutoff
}

/** The number to name under a chart drawn from readings when the page was cut. */
val ChartDetailStore.rawChartCapLimit: Int?
    get() = recentPageCapLimit.takeIf { activePartOfDay == null && displaySeries?.points.isNullOrEmpty() }
