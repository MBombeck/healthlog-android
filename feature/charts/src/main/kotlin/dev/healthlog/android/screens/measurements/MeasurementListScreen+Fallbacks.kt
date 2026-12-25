package dev.healthlog.android.screens.measurements

import dev.healthlog.android.models.Measurement
import dev.healthlog.android.repositories.recent
import dev.healthlog.android.repositories.series
import dev.healthlog.android.services.HLLog
import dev.healthlog.android.stores.ChartDetailStore
import dev.healthlog.android.stores.kindSupportsSeries
import dev.healthlog.android.stores.measurementsFromSeriesPoints
import dev.healthlog.android.util.HLError

/**
 * Rows for a page that came back empty, so the list never says "no data" while
 * the chart has some. A kind with a series takes its rows from there, as the
 * chart does; any other is asked for once more, over ten years.
 */
internal suspend fun MeasurementListModel.seriesFallbackRows(): List<Measurement> {
    if (!ChartDetailStore.kindSupportsSeries(kind)) return wideRecentRows()
    return try {
        ChartDetailStore.measurementsFromSeriesPoints(repo.series(kind = kind, days = 3650).points, kind)
    } catch (error: HLError) {
        HLLog.api.warning("MeasurementList: series fallback failed for ${kind.rawValue}: ${error.logLabel}")
        emptyList()
    }
}

/** A failure here leaves the empty list standing. */
internal suspend fun MeasurementListModel.wideRecentRows(): List<Measurement> = try {
    repo.recent(kind = kind, limit = 2000)
} catch (_: HLError) {
    emptyList()
}
