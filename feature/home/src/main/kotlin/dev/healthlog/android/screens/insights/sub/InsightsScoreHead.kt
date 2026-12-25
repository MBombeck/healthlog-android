package dev.healthlog.android.screens.insights.sub

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.isTraversalGroup
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.healthlog.android.designsystem.DynamicTypeSize
import dev.healthlog.android.designsystem.Font
import dev.healthlog.android.designsystem.HLAdaptiveGrid
import dev.healthlog.android.designsystem.HLLayout
import dev.healthlog.android.designsystem.HLScoreRingBand
import dev.healthlog.android.designsystem.HLScoreRingLockup
import dev.healthlog.android.designsystem.HLSectionHeader
import dev.healthlog.android.designsystem.HLSectionRank
import dev.healthlog.android.designsystem.HLSpace
import dev.healthlog.android.designsystem.HLTileRole
import dev.healthlog.android.designsystem.HlContainerGap
import dev.healthlog.android.designsystem.LocalDynamicTypeSize
import dev.healthlog.android.designsystem.Sheet
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.designsystem.scaledMetric
import dev.healthlog.android.models.DerivedMetricDTO
import dev.healthlog.android.models.HealthScore
import dev.healthlog.android.models.InsightsLayoutSectionId
import dev.healthlog.android.models.ScoreRingID
import dev.healthlog.android.models.ServerFeatureKey
import dev.healthlog.android.models.ServerFeatureKeys
import dev.healthlog.android.models.visibleSectionIds
import dev.healthlog.android.screens.insights.InsightsDoors
import dev.healthlog.android.screens.insights.InsightsScoreCardDetail
import dev.healthlog.android.screens.insights.InsightsScoreCardsSkeleton
import dev.healthlog.android.screens.mood.filter
import dev.healthlog.android.stores.AppContainer
import dev.healthlog.android.stores.load
import dev.healthlog.android.util.HlFreshTask
import dev.healthlog.android.util.LoadFreshness
import dev.healthlog.android.util.observed

/** The scores at the head of the insights: readiness, sleep, health, those the person picked, and the cycle. */
@Composable
fun InsightsScoreHead(
    models: List<InsightsScoreTileModel>,
    container: AppContainer,
    doors: InsightsDoors,
    /** The id a long press hides, null where the choice of the rings decides. */
    hideableID: (String) -> String? = { null },
) {
    if (models.isEmpty()) return
    var detail by remember { mutableStateOf<InsightsScoreCardDetail?>(null) }
    val typeSize = LocalDynamicTypeSize.current
    val nameLines = InsightsScoreTile.nameLines(models.map { it.name })
    val region = localizedString("insights.scores.regionLabel")
    val tile = @Composable { model: InsightsScoreTileModel, diameter: Dp ->
        HideScoreCardMenu(if (model.id in InsightsScoreHead.optionalIDs) hideableID(model.id) else null, container.overview.wellnessCardVisibilityStore) {
            InsightsScoreTile(model, ringDiameter = diameter, nameLines = nameLines) { destination ->
                when (destination) {
                    is InsightsScoreTileModel.Destination.Score -> detail = destination.detail
                    InsightsScoreTileModel.Destination.Cycle -> doors.openCycle()
                }
            }
        }
    }
    HlContainerGap(HLLayout.cardGap) {
        Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(HLLayout.cardGap)) {
            HLSectionHeader(localizedString("insights.scores.heading"), rank = HLSectionRank.area)
            Box(Modifier.testTag("insights.scoreHead").semantics { contentDescription = region; isTraversalGroup = true }) {
                if (typeSize.isAccessibilitySize) {
                    HLAdaptiveGrid(
                        InsightsScoreRowLayout.minimumTileWidth, InsightsScoreRowLayout.accessibilityColumns(typeSize), maximumTileWidth = null, spacing = InsightsScoreRowLayout.gap,
                    ) { for (model in models) tile(model, HLScoreRingLockup.tileDiameter) }
                } else {
                    // `@ScaledMetric(relativeTo: .caption)`
                    HLScoreRingBand(
                        models, id = { it.id }, minimumTileWidth = InsightsScoreRowLayout.bandMinimum(scaledMetric(InsightsScoreRowLayout.minimumTileWidth, Font.TextStyle.caption)),
                        spacing = InsightsScoreRowLayout.gap, bleed = HLLayout.pageMargin, narrowestTile = InsightsScoreTile.ringDiameter,
                    ) { tile(it, InsightsScoreTile.ringDiameter) }
                }
            }
        }
    }
    Sheet(detail, onDismiss = { detail = null }) { InsightsScoreDetailRoute(it, container, doors) }
}

object InsightsScoreHead {
    val derivedIDs = listOf("READINESS", "SLEEP_SCORE")

    /** Scores whose number the person may not want at the head. */
    val optionalIDs = listOf("RECOVERY_SCORE", "STRESS_SCORE", "STRAIN_SCORE")

    /** The tiles in their order. The cycle never stands alone. */
    fun tiles(
        metrics: List<DerivedMetricDTO>,
        healthScore: HealthScore?,
        optional: List<String> = emptyList(),
        cycle: InsightsScoreTileModel? = null,
        contract: Boolean = ServerFeatureKeys.isOpen(ServerFeatureKey.scoreOrigin),
        shortLabels: Boolean = ServerFeatureKeys.isOpen(ServerFeatureKey.insightsScoreShortLabels),
    ): List<InsightsScoreTileModel> {
        val byMetric = metrics.associateBy { it.metric }
        fun derived(ids: List<String>) =
            ids.mapNotNull { id -> byMetric[id]?.takeIf(InsightsScoreCardsBlock::isRenderableScore) }.map { InsightsScoreTileModel.derived(it, contract, shortLabels) }
        val scores = derived(derivedIDs) + listOfNotNull(healthScore?.let { InsightsScoreTileModel.health(it, shortLabels) }) + derived(optional.filter { it in optionalIDs })
        return if (scores.isEmpty()) scores else scores + listOfNotNull(cycle)
    }

    fun optionalScores(selection: List<ScoreRingID>?, hidden: Set<String>): List<String> = InsightsScoreCardResolution.visibleOrderedIDs(optionalIDs, selection, hidden)
}

object InsightsScoreRowLayout {
    val minimumTileWidth: Dp = 100.dp
    val gap: Dp = HLSpace.sm

    fun bandMinimum(scaled: Dp): Dp = maxOf(HLTileRole.ring.minimumWidth, scaled)

    fun accessibilityColumns(size: DynamicTypeSize): Int = if (size >= DynamicTypeSize.accessibility3) 1 else 2
}

/** The row with its data, and its outline while the server still works the scores out. */
@Composable
fun InsightsScoreHeadSlot(container: AppContainer, doors: InsightsDoors) {
    if (!InsightsOverviewGate.isVisible(InsightsOverviewDataSlot.wellnessScores, container.moduleGate)) return
    val derived = container.overview.derivedInsightsStore
    val health = container.overview.healthScoreStore
    val selection = explicitSelection(container.overview.dashboardLayoutStore)
    val featureKeys = ServerFeatureKeys.observed.value
    val cycleStore = container.cycleStore.takeIf {
        container.cycleGate.isCycleTrackingAvailable && InsightsLayoutSectionId.cycleSummary in container.overview.insightsLayoutStore.layout.visibleSectionIds && !it.isDisabled
    }
    val cycle = cycleStore?.verdict?.verdict?.let { InsightsScoreTileModel.cycle(it, cycleStore.prediction, stillLearning = InsightsCycleTile.isStillLearning(cycleStore)) }
    // The parts come with the page, so a tap on the ring opens it filled.
    HlFreshTask(health.score?.score ?: "none") {
        if (health.score == null) return@HlFreshTask true
        health.loadPillars()
        health.loadHistory()
        LoadFreshness.arrived(health.pillarError)
    }
    LaunchedEffect(cycleStore != null) { cycleStore?.load() }
    val tiles = InsightsScoreHead.tiles(
        derived.metrics, health.score, InsightsScoreHead.optionalScores(selection, container.overview.wellnessCardVisibilityStore.hiddenIDs), cycle,
        contract = ServerFeatureKeys.isOpen(ServerFeatureKey.scoreOrigin, stored = featureKeys),
        shortLabels = ServerFeatureKeys.isOpen(ServerFeatureKey.insightsScoreShortLabels, stored = featureKeys),
    )
    InsightsScoreHead(tiles, container, doors) { id ->
        id.takeUnless { selection != null && it in InsightsScoreCardResolution.selectionGovernedIDs(InsightsScoreHead.optionalIDs) }
    }
    if (derived.warming && derived.presentable.isEmpty()) InsightsScoreCardsSkeleton()
}

// omitted: Tile, model: the tiles are resolved in one step, and the tile knows where it leads
// omitted: Row, row, peek, maximumTileWidth: HLScoreRingBandLayout.arrangement, which its own tests hold
// inlined: onSelectMetric, onSelectMood: InsightsDoors
// inlined: scrolls, shownOptionalIDs, visibility: values of the composables above
// omitted: tileWidth, HLLayout.tileMaxWidth 0 of 1: a wide window; the phone has one column
