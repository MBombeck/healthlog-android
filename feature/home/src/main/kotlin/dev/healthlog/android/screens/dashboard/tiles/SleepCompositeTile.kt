package dev.healthlog.android.screens.dashboard.tiles

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.testTag
import androidx.compose.ui.unit.dp
import dev.healthlog.android.designsystem.Circle
import dev.healthlog.android.designsystem.HLCard
import dev.healthlog.android.designsystem.HLChartStyle
import dev.healthlog.android.designsystem.HLChartTints
import dev.healthlog.android.designsystem.HLColor
import dev.healthlog.android.designsystem.HLSpace
import dev.healthlog.android.designsystem.HLTextRole
import dev.healthlog.android.designsystem.HLTileHeaderRow
import dev.healthlog.android.designsystem.RoundedRectangle
import dev.healthlog.android.designsystem.Text
import dev.healthlog.android.designsystem.TrendChip
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.models.DashboardMetric
import dev.healthlog.android.models.MetricKind
import dev.healthlog.android.models.descriptor
import dev.healthlog.android.models.formattedPrimary
import dev.healthlog.android.repositories.series
import dev.healthlog.android.util.HLNumberFormat
import dev.healthlog.android.util.emDashPlaceholder
import dev.healthlog.android.util.localized

object SleepCompositeTile {
    /** In minutes. */
    data class StagesBreakdown(val core: Double, val rem: Double, val deep: Double, val awake: Double) {
        val total: Double get() = core + rem + deep + awake
    }

    const val rowUnit = "h"

    /** "7,2" */
    fun rowHours(hours: Double?): String = hours?.takeIf { it.isFinite() }?.let { HLNumberFormat.decimal(it, fractionDigits = 1) } ?: emDashPlaceholder

    fun combinedLabel(metric: DashboardMetric, stages: StagesBreakdown?, verdicts: TileTrendVerdicts): String {
        val title = MetricKind.sleep.descriptor.title
        val trend = verdicts.trend(metric).spokenDirection?.let { it + metric.spokenVerdictSuffix(verdicts) }
        val value = if (stages != null && stages.total > 0) {
            localized(
                "dashboard.sleep.a11y.stages %@ %@ %lld %lld %lld %lld",
                title, metric.formattedPrimary(), stages.deep.toInt(), stages.rem.toInt(), stages.core.toInt(), stages.awake.toInt(),
            )
        } else {
            "$title: ${metric.formattedPrimary()}"
        }
        return listOfNotNull(value, trend).joinToString(" ")
    }
}

/** The tile of the sleep, with a strip of its phases where the server sends them. */
@Composable
fun SleepCompositeTile(
    metric: DashboardMetric,
    modifier: Modifier = Modifier,
    stages: SleepCompositeTile.StagesBreakdown? = null,
    trendVerdicts: TileTrendVerdicts = TileTrendVerdicts.none,
    size: HLDashboardTile.Size = HLDashboardTile.Size.compact,
) {
    val spoken = SleepCompositeTile.combinedLabel(metric, stages, trendVerdicts)
    val said = modifier.clearAndSetSemantics {
        contentDescription = spoken
        testTag = "tile.${MetricKind.sleep.rawValue}"
    }
    val header = @Composable {
        HLTileHeaderRow(MetricKind.sleep.descriptor.sfSymbol, MetricKind.sleep.descriptor.titleCompact) { TrendChip(trendVerdicts.trend(metric), mode = trendVerdicts.mode(metric)) }
    }
    val hours = SleepCompositeTile.rowHours(metric.latestValue)
    when (size) {
        HLDashboardTile.Size.row -> HLRowTile(said, metric.sparkline) {
            header()
            Column {
                TileValue(hours)
                TileUnit(SleepCompositeTile.rowUnit)
            }
        }
        HLDashboardTile.Size.compact -> HLCard(modifier = said) {
            Column(verticalArrangement = Arrangement.spacedBy(HLSpace.sm)) {
                header()
                Row(horizontalArrangement = Arrangement.spacedBy(HLSpace.xs)) {
                    TileValue(hours, modifier = Modifier.alignByBaseline())
                    TileUnit(SleepCompositeTile.rowUnit, Modifier.alignByBaseline())
                }
                if (stages != null && stages.total > 0) {
                    Box(Modifier.fillMaxWidth().height(HLChartStyle.heightCompact), Alignment.CenterStart) { StagesStrip(stages) }
                    StagesLegend()
                } else {
                    TileCourse(metric.sparkline)
                    Text(" ", HLTextRole.rowSubtitle)
                }
            }
        }
    }
}

@Composable
private fun StagesStrip(stages: SleepCompositeTile.StagesBreakdown) =
    Row(Modifier.fillMaxWidth().height(8.dp).clip(RoundedRectangle(cornerRadius = 3.dp)), Arrangement.spacedBy(HLSpace.hair)) {
        for ((minutes, color) in listOf(
            stages.deep to HLChartTints.series, stages.rem to HLChartTints.seriesMid, stages.core to HLChartTints.seriesLow, stages.awake to HLColor.statusWarn,
        )) {
            if (minutes > 0) Box(Modifier.weight(minutes.toFloat()).fillMaxHeight().background(color))
        }
    }

@Composable
private fun StagesLegend() = Row(horizontalArrangement = Arrangement.spacedBy(HLSpace.sm)) {
    for ((key, color) in listOf(
        "sleep.stage.deep" to HLChartTints.series, "sleep.stage.rem" to HLChartTints.seriesMid, "sleep.stage.core" to HLChartTints.seriesLow, "sleep.stage.awake" to HLColor.statusWarn,
    )) {
        Row(horizontalArrangement = Arrangement.spacedBy(HLSpace.xs), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(6.dp).background(color, Circle))
            Text(localizedString(key), HLTextRole.chartMark, lineLimit = 1, minimumScaleFactor = 0.8f)
        }
    }
}

// omitted: matchedNamespace: the number does not fly into the page here
// inlined: header, value, rowValue, composite, segment: SleepCompositeTile
// inlined: HLTileSparkline, role tileValue 0 of 2, role valueUnit 0 of 2: TileCourse, TileValue and TileUnit of HLDashboardTile
// inlined: t_trend_rising_d27a, t_trend_falling_ef7d, t_trend_stable_5b69: TrendIndicator.spokenDirection
