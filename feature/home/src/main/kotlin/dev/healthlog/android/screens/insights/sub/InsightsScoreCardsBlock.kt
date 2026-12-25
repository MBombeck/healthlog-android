package dev.healthlog.android.screens.insights.sub

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import dev.healthlog.android.models.displayName
import dev.healthlog.android.designsystem.Button
import dev.healthlog.android.designsystem.ContextMenu
import dev.healthlog.android.designsystem.HLAdaptiveGrid
import dev.healthlog.android.designsystem.HLCard
import dev.healthlog.android.designsystem.HLIconButton
import dev.healthlog.android.designsystem.HLLayout
import dev.healthlog.android.designsystem.HLSectionHeader
import dev.healthlog.android.designsystem.HLSectionRank
import dev.healthlog.android.designsystem.HLSpace
import dev.healthlog.android.designsystem.HLTextRole
import dev.healthlog.android.designsystem.HLTileRole
import dev.healthlog.android.designsystem.HlContainerGap
import dev.healthlog.android.designsystem.Sheet
import dev.healthlog.android.designsystem.Text
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.models.DerivedMetricDTO
import dev.healthlog.android.models.ScoreRingID
import dev.healthlog.android.models.ServerName
import dev.healthlog.android.models.hasExplicitScoreRingSelection
import dev.healthlog.android.screens.dashboard.HeroRingsEdit
import dev.healthlog.android.screens.dashboard.ScoreRingSelectionSheet
import dev.healthlog.android.screens.insights.InsightsDoors
import dev.healthlog.android.screens.insights.InsightsScoreCardDetail
import dev.healthlog.android.screens.insights.WellnessScorePresentation
import dev.healthlog.android.screens.mood.filter
import dev.healthlog.android.stores.AppContainer
import dev.healthlog.android.stores.DashboardLayoutStore
import dev.healthlog.android.stores.WellnessCardVisibilityStore
import dev.healthlog.android.util.Task
import dev.healthlog.android.util.localized

/** The scores that are no ring at the head: the fitness, the age of the vessels, the balance of the variability. */
@Composable
fun InsightsScoreCardsBlock(metrics: List<DerivedMetricDTO>, container: AppContainer, doors: InsightsDoors) {
    val visibility = container.overview.wellnessCardVisibilityStore
    val layoutStore = container.overview.dashboardLayoutStore
    val selection = explicitSelection(layoutStore)
    var detail by remember { mutableStateOf<InsightsScoreCardDetail?>(null) }
    var showRingPicker by remember { mutableStateOf(false) }
    val byMetric = metrics.associateBy { it.metric }
    val tiles = InsightsScoreCardResolution.visibleOrderedIDs(InsightsScoreCardsBlock.hideableCardOrder, selection, visibility.hiddenIDs)
        // The scores with a ring stand at the head.
        .filter { it !in InsightsScoreHead.optionalIDs }
        .mapNotNull { id -> byMetric[id]?.let(InsightsDerivedValueTileModel::make) }
    if (tiles.isEmpty()) return
    HlContainerGap(HLLayout.cardGap) {
        Column(Modifier.fillMaxWidth().testTag("insights.scoreCards"), Arrangement.spacedBy(HLLayout.cardGap)) {
            HLSectionHeader(localizedString("Your health scores"), rank = HLSectionRank.area) {
                HLIconButton("slider.horizontal.3", localizedString("Choose which scores to show"), Modifier.testTag("insights.scoreCards.edit")) { showRingPicker = true }
            }
            HLAdaptiveGrid(HLTileRole.metric, evenColumns = true) {
                for (tile in tiles) {
                    HideScoreCardMenu(tile.id.takeUnless { selection != null && it in InsightsScoreCardResolution.selectionGovernedIDs(InsightsScoreCardsBlock.hideableCardOrder) }, visibility) {
                        InsightsDerivedValueTile(tile) { byMetric[tile.id]?.let { detail = InsightsScoreCardDetail.Derived(it) } }
                    }
                }
            }
        }
    }
    Sheet(detail, onDismiss = { detail = null }) { InsightsScoreDetailRoute(it, container, doors) }
    Sheet(showRingPicker, onDismiss = { showRingPicker = false }) {
        ScoreRingSelectionSheet(
            layoutStore.selectedScoreRings, layoutStore.heroRingOrder, HeroRingsEdit.current(layoutStore, container.overview.dailyDigestStore),
        ) { chosen, order -> Task { layoutStore.setScoreRings(selected = chosen, heroOrder = order) } }
    }
}

/** Which scores the person picked as rings. Null when nobody chose. */
internal fun explicitSelection(store: DashboardLayoutStore): List<ScoreRingID>? = if (store.hasExplicitScoreRingSelection) store.selectedScoreRings else null

object InsightsScoreCardsBlock {
    val ringScoreOrder = listOf("RECOVERY_SCORE")
    val estimateIDs = listOf("STRESS_SCORE", "STRAIN_SCORE")
    const val gaugeID = "FITNESS_AGE"
    const val vascularID = "VASCULAR_AGE_DELTA"
    const val hrvBalanceID = "HRV_BALANCE"
    const val deviationID = "COINCIDENT_DEVIATION"

    // From `InsightsScoreCardsBlock+Visibility.swift`.

    /** Every card that can be hidden, in the order of the page. */
    val hideableCardOrder: List<String> = ringScoreOrder + listOf(gaugeID, vascularID, hrvBalanceID) + estimateIDs

    fun isRenderableScore(dto: DerivedMetricDTO?): Boolean = dto != null && dto.isOK && dto.value != null

    fun isCardPresent(id: String, `in`: List<DerivedMetricDTO>): Boolean {
        val dto = `in`.firstOrNull { it.metric == id } ?: return false
        return when (id) {
            gaugeID -> dto.value != null
            hrvBalanceID -> isRenderableScore(dto) && WellnessScorePresentation.hrvBalanceValueText(dto) != null
            else -> isRenderableScore(dto)
        }
    }
}

/** Which cards are shown: the choice of the rings decides over those it can choose, a card hidden by hand over the rest. */
object InsightsScoreCardResolution {
    fun selectionGovernedIDs(catalogue: List<String>): Set<String> = catalogue.filter { id -> ScoreRingID.entries.any { it.rawValue == id } }.toSet()

    fun visibleOrderedIDs(catalogue: List<String>, selection: List<ScoreRingID>?, hidden: Set<String>): List<String> {
        if (selection == null) return catalogue.filter { it !in hidden }
        val governed = selectionGovernedIDs(catalogue)
        return selection.map { it.rawValue }.filter { it in governed } + catalogue.filter { it !in governed && it !in hidden }
    }
}

/** A long press offers to hide the card. Without an [id] there is nothing to hide. */
@Composable
internal fun HideScoreCardMenu(id: String?, store: WellnessCardVisibilityStore, content: @Composable () -> Unit) {
    val hide = localizedString("Hide card")
    ContextMenu({ if (id != null) Button(hide, systemImage = "eye.slash") { store.hide(id) } }, isEnabled = id != null, content = content)
}

/** How many vital signs stand outside their usual band today. Without any there is no section. */
@Composable
fun InsightsSignalsOfTheDaySection(metrics: List<DerivedMetricDTO>) {
    val summary = metrics.firstOrNull { it.metric == InsightsScoreCardsBlock.deviationID }?.let(WellnessScorePresentation::deviationSummary)
    if (summary == null || !WellnessScorePresentation.showsSignalsSection(summary)) return
    HLSectionHeader(localizedString("Signals of the day"), rank = HLSectionRank.area)
    HLCard(modifier = Modifier.testTag("insights.scoreCard.COINCIDENT_DEVIATION").semantics(mergeDescendants = true) {}) {
        Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(HLSpace.xs)) {
            Text(localizedString("%lld of your vitals are outside their usual range today.", summary.contributingCount), HLTextRole.factLabel)
            WellnessScorePresentation.factorsText(summary)?.let { Text(it, HLTextRole.footnote) }
        }
    }
}

/** What may stand behind the signals. An illness explains them; a sign without a name is left out. */
fun WellnessScorePresentation.factorsText(summary: WellnessScorePresentation.DeviationSummary): String? {
    if (summary.illnessExplained) return localized("insights.derived.coincident.illnessExplained")
    val named = summary.contributing.mapNotNull { ServerName.kind(it)?.displayName }.distinct()
    return if (named.isEmpty()) null else localized("Possible factors: %@", named.joinToString(", "))
}

// inlined: InsightsScoreCardDetail: InsightsScoreCardDetail.kt in the charts module
// inlined: showsSignals, hasAnyContent, SignalsOfTheDayCard, orderedCardIDs, hideableID, ringPicker, bodyText, factorsText: the two sections above; the signals have a section of their own on the page
// omitted: InsightsTileGrid, columnCount, columns: HLAdaptiveGrid knows the columns of each text size
// omitted: Your vitals are all within their usual range today.: the section stands only when something is outside
// inlined: healthScore: the store in the container
// inlined: onSelectMetric, onSelectMood: InsightsDoors
// inlined: grid: the rows above
// inlined: SignalsOfTheDayCard: the card of the deviations above
// omitted: hlAnchored: a sheet of the phone comes from below
// omitted: t_your_vitals_are_all_within_their_usual_r_be8c: the section stands only when something is outside
