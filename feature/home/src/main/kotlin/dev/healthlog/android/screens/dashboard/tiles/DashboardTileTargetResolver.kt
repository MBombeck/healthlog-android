package dev.healthlog.android.screens.dashboard.tiles

import dev.healthlog.android.designsystem.RangeBand
import dev.healthlog.android.designsystem.range
import dev.healthlog.android.models.ComprehensiveDigest
import dev.healthlog.android.models.InsightsTargetsResponseDTO
import dev.healthlog.android.models.MetricKind
import dev.healthlog.android.models.MetricKindDescriptor
import dev.healthlog.android.models.UnitPreferences
import dev.healthlog.android.models.availabilitySummaryKey
import dev.healthlog.android.models.descriptor
import dev.healthlog.android.screens.charts.MetricChartMath
import dev.healthlog.android.screens.insights.InsightsTargetRangeBand

/** The means and the target band of a tile, from what the server counted. */
object DashboardTileTargetResolver {
    /** In the units of the server. */
    data class Averages(val avg7: Double?, val avg30: Double?)

    /** Null for the blood pressure: its summary is the upper value alone, which would stand beside a pair. */
    fun averages(`for`: MetricKind, digest: ComprehensiveDigest?): Averages? {
        if (`for`.isPair) return null
        val summary = `for`.availabilitySummaryKey?.let { digest?.summaries?.get(it) } ?: return null
        return if (summary.avg7 == null && summary.avg30 == null) null else Averages(summary.avg7, summary.avg30)
    }

    /** The band follows the series of the tile: the server's PULSE is the one at rest, the plain pulse has none. */
    fun targetBand(`for`: MetricKind, targets: InsightsTargetsResponseDTO?, units: UnitPreferences): RangeBand? {
        if (`for`.isPair) return null
        val type = MetricChartMath.bandTargetType(`for`) ?: return null
        val target = targets?.targets?.firstOrNull { it.type == type } ?: return null
        return InsightsTargetRangeBand.rangeBand(
            range = target.range,
            insufficient = target.insufficientData,
            daysInRange30d = target.daysInRange30d,
            daysLogged30d = target.daysLogged30d,
            unit = target.unit,
            type = target.type,
            units = units,
        )
    }

    private val MetricKind.isPair: Boolean get() = this.descriptor.formatStyle == MetricKindDescriptor.FormatStyle.bloodPressureCompound
}
