package dev.healthlog.android.screens.settings.sub

import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import dev.healthlog.android.designsystem.HLDeleteAction
import dev.healthlog.android.designsystem.HLDeleteButton
import dev.healthlog.android.designsystem.HLEmptyNote
import dev.healthlog.android.designsystem.HLForm
import dev.healthlog.android.designsystem.HLNavigationPage
import dev.healthlog.android.designsystem.HLRow
import dev.healthlog.android.designsystem.HLRowAccessory
import dev.healthlog.android.designsystem.HLSectionHeader
import dev.healthlog.android.designsystem.HLSettingsToggleRow
import dev.healthlog.android.designsystem.HLTextRole
import dev.healthlog.android.designsystem.HlErrorBannerOverlay
import dev.healthlog.android.designsystem.Section
import dev.healthlog.android.designsystem.Text
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.models.InsightsLayoutTileId
import dev.healthlog.android.models.displayName
import dev.healthlog.android.screens.insights.InsightsContainerScreen
import dev.healthlog.android.screens.insights.InsightsDerivedCopy
import dev.healthlog.android.screens.insights.InsightsSpecialPage
import dev.healthlog.android.screens.insights.InsightsTabSlug
import dev.healthlog.android.screens.insights.sub.InsightsScoreCardResolution
import dev.healthlog.android.screens.insights.sub.InsightsScoreCardsBlock
import dev.healthlog.android.stores.AppContainer
import dev.healthlog.android.stores.InsightsLayoutStore
import dev.healthlog.android.util.Task
import dev.healthlog.android.util.localized

/** Pushed from the settings or a page of the insights. */
@Composable
fun SettingsInsightsCustomizationScreen(container: AppContainer, onBack: () -> Unit) =
    HLNavigationPage(onBack, title = localizedString("settings.appearance.insightsTabs")) { SettingsInsightsCustomizationScreen(container) }

/** The pages of the strip, the sections of the overview and the cards of the scores: what shows, and in which order. In a sheet the frame is its own. */
@Composable
fun SettingsInsightsCustomizationScreen(container: AppContainer) {
    val store = container.overview.insightsLayoutStore
    val scroll = rememberScrollState()
    LaunchedEffect(Unit) { store.load() }
    HlErrorBannerOverlay(store.error, retry = { Task { store.refresh() } }) {
        HLForm(Modifier.testTag("settings.insights.customize"), scroll) {
            Section(
                header = { HLSectionHeader(localizedString("settings.appearance.insightsTabs.section")) },
                footer = { Text(localizedString("Hidden tabs leave the strip and their page. Tabs without data stay hidden even when enabled."), HLTextRole.rowSubtitle) },
            ) {
                // Always the first one, so it has neither a switch nor a handle.
                HLRow(SettingsInsightsCustomizationScreen.label(InsightsLayoutTileId.overview), Modifier.testTag("settings.insights.row.overview.pinned"), accessory = HLRowAccessory.Symbol("pin.fill"))
                val ids = SettingsInsightsCustomizationScreen.orderedTiles(store)
                if (ids.isEmpty()) {
                    HLEmptyNote(localizedString("No tabs loaded yet."))
                } else {
                    ReorderableToggles(
                        ids, scroll, SettingsInsightsCustomizationScreen::label, identifier = { "settings.insights.toggle.$it" },
                        isOn = { id -> store.layout.tiles.firstOrNull { it.id == id }?.visible == true }, onToggle = { Task { store.toggleVisible(forId = it) } },
                    ) { order -> Task { store.reorder(SettingsInsightsCustomizationScreen.reordered(order, store)) } }
                }
            }
            InsightsOverviewSectionsList(store, scroll)
            ScoreCards(container)
            Section {
                HLDeleteButton(HLDeleteButton.Form.row, SettingsInsightsCustomizationScreen.resetAction { store.resetToDefaults() }, title = localizedString("Reset to default"))
            }
        }
    }
}

/** The cards of scores the person can hide on this phone: those there are, and those hidden already. */
@Composable
private fun ScoreCards(container: AppContainer) {
    val visibility = container.overview.wellnessCardVisibilityStore
    val governed = if (container.overview.dashboardLayoutStore.hasExplicitScoreRingSelection) {
        InsightsScoreCardResolution.selectionGovernedIDs(catalogue = InsightsScoreCardsBlock.hideableCardOrder)
    } else {
        emptySet()
    }
    val metrics = container.overview.derivedInsightsStore.metrics
    val ids = InsightsScoreCardsBlock.hideableCardOrder.filter { it !in governed && (InsightsScoreCardsBlock.isCardPresent(it, `in` = metrics) || visibility.isHidden(it)) }
    if (ids.isEmpty()) return
    Section(header = { HLSectionHeader(localizedString("Score cards")) }) {
        for (id in ids) {
            HLSettingsToggleRow(
                title = InsightsDerivedCopy.title(`for` = id), description = null, isOn = !visibility.isHidden(id), onChange = { visibility.setHidden(id, !it) },
                accessibilityID = "settings.insights.scoreCard.$id",
            )
        }
    }
}

object SettingsInsightsCustomizationScreen {
    /** Whether the slug has a page in this app. */
    private fun hasPage(id: String): Boolean = InsightsTabSlug.metricKind(forSlug = id) != null || InsightsSpecialPage.page(forSlug = id)?.let { it in InsightsContainerScreen.specialPages } == true

    fun orderedTiles(store: InsightsLayoutStore): List<String> = store.layout.stripCustomizableTiles.map { it.id }.filter(::hasPage)

    /** The full order to write: what this app does not show keeps its place. */
    fun reordered(shown: List<String>, store: InsightsLayoutStore): List<String> {
        val all = store.layout.stripCustomizableTiles.map { it.id }
        return listOf(InsightsLayoutTileId.overview) + InsightsOverviewSectionsList.merge(shown, into = all, hidden = all.filterNot(::hasPage).toSet())
    }

    /** It throws away an order somebody made, so it asks. */
    fun resetAction(perform: suspend () -> Unit): HLDeleteAction =
        HLDeleteAction.confirmed(title = localized("Reset to defaults?"), word = localized("Reset"), symbol = "arrow.uturn.backward", perform = perform)

    fun label(id: String): String = when (id) {
        InsightsLayoutTileId.overview -> localized("Overview")
        InsightsLayoutTileId.bloodPressure -> localized("Blood pressure")
        InsightsLayoutTileId.pulse -> localized("Pulse")
        InsightsLayoutTileId.oxygen -> localized("Oxygen saturation")
        InsightsLayoutTileId.bodyTemperature -> localized("Body temperature")
        InsightsLayoutTileId.weight -> localized("Weight")
        InsightsLayoutTileId.bmi -> localized("BMI")
        InsightsLayoutTileId.activeEnergy -> localized("Steps")
        InsightsLayoutTileId.workouts -> localized("Workouts")
        InsightsLayoutTileId.sleep -> localized("Sleep")
        InsightsLayoutTileId.restingPulse -> localized("Resting heart rate")
        InsightsLayoutTileId.hrv -> localized("HRV")
        InsightsLayoutTileId.mood -> localized("Mood")
        InsightsLayoutTileId.medications -> localized("Compliance")
        else -> InsightsTabSlug.metricKind(forSlug = id)?.displayName ?: InsightsSpecialPage.page(forSlug = id)?.title ?: id
    }
}

// inlined: tilesSection, overviewPinnedRow, scoreCardsSection, scoreToggleRow, scoreCardBinding, scoreCardIDs, footerSection, toggleRow, moveTiles, binding, fallbackLabel: the parts above
// omitted: editMode, listStyle: HLReorderableRows can always be moved
// inlined: ErrorBanner: HlErrorBannerOverlay
// inlined: HLRowTitle: title of the row
