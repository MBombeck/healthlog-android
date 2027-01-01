package dev.healthlog.android.screens.dashboard

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import dev.healthlog.android.designsystem.Button
import dev.healthlog.android.designsystem.HLAdaptiveGrid
import dev.healthlog.android.designsystem.HLButton
import dev.healthlog.android.designsystem.HLCard
import dev.healthlog.android.designsystem.HLHomeCardStack
import dev.healthlog.android.designsystem.HLLinkButton
import dev.healthlog.android.designsystem.HLMotion
import dev.healthlog.android.designsystem.HLPageColumnSide.leading
import dev.healthlog.android.designsystem.HLPressableButtonStyle
import dev.healthlog.android.designsystem.HLRowIndicator
import dev.healthlog.android.designsystem.HLRowTitle
import dev.healthlog.android.designsystem.HLSpace
import dev.healthlog.android.designsystem.HLText
import dev.healthlog.android.designsystem.HLTextRole
import dev.healthlog.android.designsystem.HLZoomTransitionRule
import dev.healthlog.android.designsystem.PinToHomeContextMenu
import dev.healthlog.android.designsystem.Text
import dev.healthlog.android.designsystem.font
import dev.healthlog.android.designsystem.foregroundStyle
import dev.healthlog.android.designsystem.hlAnimation
import dev.healthlog.android.designsystem.hlPressable
import dev.healthlog.android.designsystem.hlScrollEntrance
import dev.healthlog.android.designsystem.hlZoomSource
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.models.ComprehensiveDigest
import dev.healthlog.android.models.DashboardMetric
import dev.healthlog.android.models.DashboardSnapshotBriefing
import dev.healthlog.android.models.Insight
import dev.healthlog.android.models.InsightRecommendation
import dev.healthlog.android.models.InsightsTargetsResponseDTO
import dev.healthlog.android.models.MetricDataState
import dev.healthlog.android.models.MetricKind
import dev.healthlog.android.models.UnitPreferences
import dev.healthlog.android.repositories.summary
import dev.healthlog.android.screens.dashboard.tiles.DashboardTileRouter
import dev.healthlog.android.screens.dashboard.tiles.HLDashboardTile
import dev.healthlog.android.stores.DashboardLayoutStore
import dev.healthlog.android.stores.UndoCoordinator
import dev.healthlog.android.util.localized

/** The hint of the server's rules, with its whole text on request and what it recommends. */
@Composable
fun HighlightInsightCard(insight: Insight?, modifier: Modifier = Modifier) {
    if (insight == null) return
    var showsBody by rememberSaveable(insight.id) { mutableStateOf(false) }
    HLCard(modifier = modifier.testTag("dashboard.highlight")) {
        HLHomeCardStack(HighlightInsightCard.title) {
            Column(Modifier.animateContentSize(hlAnimation(HLMotion.spring())), verticalArrangement = Arrangement.spacedBy(HLSpace.sm)) {
                Text(insight.title, font = HLRowTitle.font, foregroundStyle = HLText.primary)
                Text(insight.summary, HLTextRole.factLabel)
                val body = insight.body?.takeIf { it.isNotBlank() }
                if (body != null) {
                    if (showsBody) Text(body, HLTextRole.factLabel)
                    HLLinkButton(
                        localizedString(if (showsBody) "dashboard.highlight.showFewer" else "dashboard.highlight.showMore"),
                        Modifier.testTag("dashboard.highlight.toggle"), alignment = HLLinkButton.Alignment.leading, isExpanded = showsBody,
                    ) { showsBody = !showsBody }
                }
                InsightRecommendationActions(insight.recommendations)
            }
        }
    }
}

object HighlightInsightCard {
    val title: String
        get() = localized("Insight")
}

@Composable
private fun InsightRecommendationActions(recommendations: List<InsightRecommendation>) {
    if (recommendations.isEmpty()) return
    val openURL = LocalUriHandler.current
    Column(Modifier.padding(top = HLSpace.xxs), verticalArrangement = Arrangement.spacedBy(HLSpace.xs)) {
        for (recommendation in recommendations) {
            key(recommendation.id) {
                val url = recommendation.actionURL?.takeIf { it.startsWith("https://") || it.startsWith("http://") }
                if (url != null) {
                    HLButton(
                        recommendation.label, Modifier.tapHint(localizedString("Opens the recommended action")),
                        systemImage = HLRowIndicator.externalSymbol, variant = HLButton.Variant.secondary,
                    ) { openURL.openUri(url) }
                } else {
                    Row(horizontalArrangement = Arrangement.spacedBy(HLSpace.xs), verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(4.dp).background(HLText.tertiary, CircleShape))
                        Text(recommendation.label, HLTextRole.factLabel)
                    }
                }
            }
        }
    }
}

/** What the tiles are drawn from beside their own values. */
class MetricsGridContext(
    val states: Map<MetricKind, MetricDataState>,
    val digest: ComprehensiveDigest? = null,
    val targets: InsightsTargetsResponseDTO? = null,
    val snapshot: DashboardSnapshotBriefing? = null,
    val units: UnitPreferences = UnitPreferences.standard,
)

/** The tiles, each the way into the page of its metric. */
@Composable
fun MetricsGrid(
    metrics: List<DashboardMetric>,
    context: MetricsGridContext,
    layoutStore: DashboardLayoutStore,
    undoCoordinator: UndoCoordinator,
    modifier: Modifier = Modifier,
    /** The kind whose place a tile holds, where that is another than it shows. */
    layoutKinds: Map<MetricKind, MetricKind> = emptyMap(),
    rowPinning: Boolean = false,
    /** The columns of the row. Null: the open grid, every tile with its chart. */
    closedRowColumns: Int? = null,
    onTap: (MetricKind) -> Unit,
) {
    val tiles = @Composable {
        for (metric in metrics) {
            key(metric.id) {
                PinToHomeContextMenu(
                    kind = layoutKinds[metric.kind] ?: metric.kind,
                    layoutStore = layoutStore,
                    undoCoordinator = undoCoordinator,
                    shownKind = metric.kind,
                    offersRowPin = rowPinning,
                ) {
                    Button({ onTap(metric.kind) }, Modifier.fillMaxSize().hlScrollEntrance().hlZoomSource(HLZoomTransitionRule.tile).testTag("dashboard.tile.${metric.kind.rawValue}"), style = hlPressable(HLPressableButtonStyle.Hover.lift)) {
                        DashboardTileRouter(
                            metric = metric,
                            dataState = context.states[metric.kind] ?: MetricDataState.Unknown,
                            modifier = Modifier.fillMaxSize(),
                            digest = context.digest,
                            targets = context.targets,
                            snapshot = context.snapshot,
                            size = if (closedRowColumns == null) HLDashboardTile.Size.compact else HLDashboardTile.Size.row,
                            units = context.units,
                        )
                    }
                }
            }
        }
    }
    if (closedRowColumns == null) {
        HLAdaptiveGrid(TodayLayout.tileRole, modifier, content = tiles)
    } else {
        HLAdaptiveGrid(minimumTileWidth = 1.dp, maximumColumns = closedRowColumns, modifier = modifier, maximumTileWidth = null, spacing = DashboardTileRow.ruleGap, content = tiles)
    }
}
// inlined: zoomNamespace, transitionPrefix, transitionID: HLZoomTransitionRule.tile, the tab of the insights grows out of it
// omitted: matchedNamespace: the number of the tile does not travel, its page comes with the whole tab
// inlined: allowsMotion: hlScrollEntrance
// omitted: liveTodayStepsOverride: Health Connect hands its steps to the server; the page reads them there
// omitted: hlSignpostFirstPaint: a mark for Instruments
