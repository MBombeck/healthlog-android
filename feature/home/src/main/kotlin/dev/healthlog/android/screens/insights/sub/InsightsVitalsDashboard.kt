package dev.healthlog.android.screens.insights.sub

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import dev.healthlog.android.designsystem.PinToHomeContextMenu
import dev.healthlog.android.designsystem.Button
import dev.healthlog.android.designsystem.HLAdaptiveGrid
import dev.healthlog.android.designsystem.HLAdaptiveStack
import dev.healthlog.android.designsystem.HLCard
import dev.healthlog.android.designsystem.HLLayout
import dev.healthlog.android.designsystem.HLPressableButtonStyle
import dev.healthlog.android.designsystem.HLSectionHeader
import dev.healthlog.android.designsystem.HLSectionRank
import dev.healthlog.android.designsystem.HLSpace
import dev.healthlog.android.designsystem.HLTileHeaderGlyph
import dev.healthlog.android.designsystem.HLTileRole
import dev.healthlog.android.designsystem.HLTileSparkline
import dev.healthlog.android.designsystem.HLTileTitleLabel
import dev.healthlog.android.designsystem.HLUnit
import dev.healthlog.android.designsystem.HLValueFormat
import dev.healthlog.android.designsystem.HLValueSize
import dev.healthlog.android.designsystem.HLValueText
import dev.healthlog.android.designsystem.HlContainerGap
import dev.healthlog.android.designsystem.TrendChip
import dev.healthlog.android.designsystem.hlPressable
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.models.DashboardMetric
import dev.healthlog.android.models.MetricKind
import dev.healthlog.android.models.MetricValueFormatter
import dev.healthlog.android.models.TrendIndicator
import dev.healthlog.android.models.UnitPreferences
import dev.healthlog.android.models.custommetrics.displayValue
import dev.healthlog.android.models.descriptor
import dev.healthlog.android.models.displayValue
import dev.healthlog.android.models.labs.displayValue
import dev.healthlog.android.models.of
import dev.healthlog.android.models.shortDisplayName
import dev.healthlog.android.models.shortTitle
import dev.healthlog.android.models.transform
import dev.healthlog.android.models.unitLabel
import dev.healthlog.android.repositories.series
import dev.healthlog.android.screens.dashboard.tiles.TileTrendVerdicts
import dev.healthlog.android.screens.dashboard.tiles.spokenTrendWithVerdict
import dev.healthlog.android.screens.timeline.symbol
import dev.healthlog.android.stores.AppContainer
import dev.healthlog.android.stores.trend

/** The vital signs at a glance: each one's newest value, its trend and its course. */
@Composable
fun InsightsVitalsDashboard(tiles: List<InsightsVitalsDashboard.VitalTile>, container: AppContainer, onSelect: (MetricKind) -> Unit) {
    if (tiles.isEmpty()) return
    HlContainerGap(HLLayout.cardGap) {
        Column(Modifier.fillMaxWidth().testTag("insights.vitals"), Arrangement.spacedBy(HLLayout.cardGap)) {
            HLSectionHeader(localizedString("Vitals"), rank = HLSectionRank.area)
            HLAdaptiveGrid(HLTileRole.history) { 
                for (tile in tiles) PinToHomeContextMenu(tile.kind, container.overview.dashboardLayoutStore, container.undoCoordinator) { VitalCard(tile) { onSelect(tile.kind) } }
            }
        }
    }
}

@Composable
private fun VitalCard(tile: InsightsVitalsDashboard.VitalTile, onTap: () -> Unit) {
    val hint = localizedString("Double-tap to open detail view")
    Button(onTap, Modifier.clearAndSetSemantics {
        contentDescription = tile.accessibilityLabel
        role = Role.Button
        testTag = "insights.vital.${tile.kind.rawValue}"
        onClick(hint) { onTap(); true }
    }, style = hlPressable(HLPressableButtonStyle.Hover.lift)) {
        HLCard {
            Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(HLSpace.sm)) {
                HLAdaptiveStack(spacing = HLSpace.sm) { row ->
                    Row(row?.run { Modifier.weight(1f) } ?: Modifier, Arrangement.spacedBy(HLSpace.xs), Alignment.CenterVertically) {
                        HLTileHeaderGlyph(tile.symbol)
                        HLTileTitleLabel(tile.shortTitle)
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(HLSpace.sm), verticalAlignment = Alignment.CenterVertically) {
                        HLValueText(tile.displayValue, tile.unit, size = HLValueSize.compact, fractionDigits = tile.fractionDigits)
                        TrendChip(tile.trend, mode = tile.mode)
                    }
                }
                if (tile.series.size >= 2) HLTileSparkline(tile.series)
            }
        }
    }
}

object InsightsVitalsDashboard {
    /** The order of the web app. */
    private val vitalOrder = listOf(
        MetricKind.restingHeartRate, MetricKind.hrv, MetricKind.respiratoryRate, MetricKind.spo2, MetricKind.bodyTemperature, MetricKind.glucose, MetricKind.weight,
    )

    class VitalTile(
        val kind: MetricKind,
        /** The short form on the one line of the tile; [accessibilityLabel] says the whole name. */
        val shortTitle: String,
        val symbol: String,
        val valueText: String,
        /** In the unit of the account. */
        val displayValue: Double?,
        val unit: HLUnit,
        val fractionDigits: IntRange,
        val trend: TrendIndicator,
        val mode: TrendChip.Mode,
        val series: List<Double>,
        val accessibilityLabel: String,
    )

    /** The vital signs that have a value. The row of the variability reads the measure of the account and names it. */
    fun tiles(
        from: List<DashboardMetric>,
        units: UnitPreferences = UnitPreferences.standard,
        verdicts: TileTrendVerdicts = TileTrendVerdicts.none,
        hrvMeasure: MetricKind = MetricKind.hrv,
    ): List<VitalTile> {
        val byKind = from.reversed().associateBy { it.kind }
        return vitalOrder.mapNotNull { slot ->
            val kind = if (slot == MetricKind.hrv) hrvMeasure else slot
            val metric = byKind[kind] ?: return@mapNotNull null
            val latest = metric.latestValue ?: return@mapNotNull null
            val descriptor = kind.descriptor
            val transform = units.transform(kind)
            val unit = transform.suffix ?: metric.unit.ifEmpty { descriptor.unitLabel }
            val value = MetricValueFormatter.formatScalar(latest, kind = kind, units = units)
            val valueText = if (unit.isEmpty()) value else "$value $unit"
            VitalTile(
                kind = slot,
                shortTitle = kind.shortDisplayName,
                symbol = descriptor.sfSymbol,
                valueText = valueText,
                displayValue = transform.display(latest).takeIf { it.isFinite() },
                unit = HLUnit.of(unit),
                fractionDigits = transform.fractionDigits?.let { it..it } ?: HLValueFormat.defaultFractionDigits,
                trend = verdicts.trend(metric),
                mode = verdicts.mode(metric),
                series = metric.sparkline,
                accessibilityLabel = listOfNotNull(descriptor.title, valueText, metric.spokenTrendWithVerdict(verdicts)).joinToString(", "),
            )
        }
    }
}

// inlined: grid, card: VitalCard
// omitted: excludedKinds: no other section of the overview shows a vital sign
// inlined: pinToHomeContextMenu: PinToHomeContextMenu around the tile
// inlined: id, metrics, trendVerdicts: InsightsVitalTile
// inlined: HLTileMetricChart: the tile draws the line of the start page
// inlined: HLLayout.cardGap 2 of 3: one grid for both widths
