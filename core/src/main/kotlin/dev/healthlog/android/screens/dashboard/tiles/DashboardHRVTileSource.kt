package dev.healthlog.android.screens.dashboard.tiles

import dev.healthlog.android.models.EmptyReason
import dev.healthlog.android.models.HRVMeasureRule
import dev.healthlog.android.models.MetricDataState
import dev.healthlog.android.models.MetricKind
import dev.healthlog.android.models.RecoveryInsightsDTO

/**
 * Which measure of the heart rate variability the tile shows: RMSSD whenever the
 * account has any, SDNN only without. RMSSD has no row in the layout, so its
 * tile stands in the place of the HRV and never beside it.
 */
object DashboardHRVTileSource {
    /**
     * The recovery family, once loaded, counts every reading of both measures.
     * Before that the RMSSD tile's own read stands in. A read still running keeps SDNN.
     */
    fun measure(family: RecoveryInsightsDTO?, rmssdState: MetricDataState?, blocked: Set<MetricKind> = emptySet()): MetricKind {
        if (family != null) return family.hrvMeasure(blocked = blocked) ?: MetricKind.hrv
        val rmssdHasReadings = rmssdState is MetricDataState.Ready || (rmssdState as? MetricDataState.Empty)?.reason is EmptyReason.OutsideRange
        // Whether there is SDNN is not known here; counting it as present lets a switched-off RMSSD give way to it, as the server does.
        return HRVMeasureRule.primary(hasReadings = { it != MetricKind.hrvRMSSD || rmssdHasReadings }, blocked = blocked) ?: MetricKind.hrv
    }
}
