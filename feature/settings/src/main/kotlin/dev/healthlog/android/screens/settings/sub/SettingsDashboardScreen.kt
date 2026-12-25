package dev.healthlog.android.screens.settings.sub

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import dev.healthlog.android.designsystem.HLAdaptiveStack
import dev.healthlog.android.designsystem.HLCard
import dev.healthlog.android.designsystem.HLCardLayout
import dev.healthlog.android.designsystem.HLNavigationPage
import dev.healthlog.android.designsystem.HLPage
import dev.healthlog.android.designsystem.HLSettingsActionRow
import dev.healthlog.android.designsystem.HLSettingsToggleRow
import dev.healthlog.android.designsystem.HLSpace
import dev.healthlog.android.designsystem.HLTextRole
import dev.healthlog.android.designsystem.MenuPicker
import dev.healthlog.android.designsystem.Sheet
import dev.healthlog.android.designsystem.Text
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.models.HeroItemKind
import dev.healthlog.android.models.HeroRingChoice
import dev.healthlog.android.models.ServerFeatureKeys
import dev.healthlog.android.screens.dashboard.HeroRingsEdit
import dev.healthlog.android.screens.dashboard.ScoreRingSelectionSheet
import dev.healthlog.android.screens.dashboard.TodayHomeD
import dev.healthlog.android.screens.settings.WebArea
import dev.healthlog.android.screens.settings.open
import dev.healthlog.android.stores.AppContainer
import dev.healthlog.android.stores.AppearanceMode
import dev.healthlog.android.stores.ComplianceHeatmapWeeks
import dev.healthlog.android.stores.DashboardLayoutStore
import dev.healthlog.android.stores.SettingsRoute
import dev.healthlog.android.stores.SettingsStore
import dev.healthlog.android.util.Task

/** How the app looks and what its start page shows. What the insights show is set in the browser until their page is here. */
@Composable
fun SettingsDashboardScreen(container: AppContainer, onBack: () -> Unit) = HLNavigationPage(onBack, title = localizedString("Appearance")) {
    val layoutStore = container.overview.dashboardLayoutStore
    LaunchedEffect(Unit) { layoutStore.load() }
    HLPage {
        SettingsPersonalizationCard(container.settingsStore)
        CustomizeCard(container, layoutStore)
    }
}

@Composable
private fun CustomizeCard(container: AppContainer, layoutStore: DashboardLayoutStore) = HLCard(localizedString("settings.appearance.customize.title"), layout = HLCardLayout.rows) {
    val openURL = LocalUriHandler.current
    val featureKeys = ServerFeatureKeys.storedValue()
    val homeD = TodayHomeD.isOn(featureKeys)
    var showHeroRings by remember { mutableStateOf(false) }
    var showHeroItems by remember { mutableStateOf(false) }
    HLSettingsToggleRow(
        // With the asks it hides the row of the scores only: an ask stands whenever something asks.
        title = localizedString(if (homeD) "settings.dashboard.scoreRowVisible" else "settings.dashboard.todayCardVisible"),
        description = null,
        isOn = layoutStore.todayCardVisible,
        onChange = { visible -> Task { layoutStore.setTodayCardVisible(visible) } },
        accessibilityID = "settings.dashboard.todayCardVisibleToggle",
    )
    HLSettingsActionRow(localizedString("settings.appearance.dashboardTiles"), HLSettingsActionRow.Presents.push, Modifier.testTag("settings.dashboard.customizeRow")) {
        container.appRouter.morePath += SettingsRoute.dashboardCustomization
    }
    HLSettingsActionRow(
        localizedString("Score rings"), HLSettingsActionRow.Presents.sheet, Modifier.testTag("settings.dashboard.heroRingsRow"),
        // The row of the start page in one's own order; before it up to three for the insights.
        subtitle = localizedString(if (HeroRingChoice.isOpen(featureKeys)) "settings.dashboard.heroRings.subtitleHome" else "settings.dashboard.heroRings.subtitle"),
    ) { showHeroRings = true }
    HLSettingsActionRow(
        localizedString(if (homeD) "daily.morning.toDo" else "Today highlights"), HLSettingsActionRow.Presents.sheet, Modifier.testTag("settings.dashboard.heroItemsRow"),
        subtitle = localizedString(if (homeD) "settings.dashboard.asks.subtitle" else "settings.dashboard.heroItems.subtitle"),
    ) { showHeroItems = true }
    HLSettingsActionRow(
        localizedString("settings.appearance.insightsTabs"), HLSettingsActionRow.Presents.external, Modifier.testTag("settings.dashboard.insightsCustomizeRow"),
    ) { openURL.open(WebArea.settingsLayout, container.configuredServer) }

    Sheet(showHeroRings, { showHeroRings = false }) {
        ScoreRingSelectionSheet(layoutStore.selectedScoreRings, layoutStore.heroRingOrder, HeroRingsEdit.current(layoutStore, container.overview.dailyDigestStore, featureKeys)) { chosen, order ->
            Task { layoutStore.setScoreRings(selected = chosen, heroOrder = order) }
        }
    }
    Sheet(showHeroItems, { showHeroItems = false }) {
        HeroItemKindSelectionSheet(layoutStore.enabledHeroItemKinds, offered = if (homeD) TodayHomeD.offeredAskKinds(featureKeys) else HeroItemKind.railKinds, asksCard = homeD) { chosen ->
            Task { layoutStore.setEnabledHeroItemKinds(TodayHomeD.sendable(chosen, featureKeys, stored = layoutStore.layout.enabledHeroItemKinds)) }
        }
    }
}

@Composable
fun SettingsPersonalizationCard(store: SettingsStore) = HLCard(localizedString("Personalization")) {
    StackedPickerRow(
        localizedString("settings.dashboard.colorScheme"), "settings.dashboard.appearancePicker", AppearanceMode.entries, store.appearance, { store.appearance = it },
    ) { localizedString(it.label) }
    StackedPickerRow(
        localizedString("Compliance heatmap"), "settings.dashboard.complianceHeatmapWeeksPicker",
        ComplianceHeatmapWeeks.entries, store.complianceHeatmapWeeks, { store.complianceHeatmapWeeks = it },
    ) { localizedString("%lld weeks", it.rawValue) }
}

private object StackedPickerRow {
    /** What the system leaves free around the words of a menu that stands alone: its known insets, not yet measured beside this page. */
    val menuInsets = PaddingValues(horizontal = 12.dp, vertical = 7.dp)
}

/** A row of the card and none of a form: as high as the menu in it. At the accessibility sizes the menu stands under its label, in the same type. */
@Composable
private fun <Value> StackedPickerRow(
    label: String, identifier: String, options: List<Value>, selection: Value, onSelect: (Value) -> Unit, title: @Composable (Value) -> String,
) = HLAdaptiveStack(Modifier.testTag(identifier)) { row ->
    val stacked = row == null
    val besides = row?.run { Modifier.weight(1f).padding(end = HLSpace.md).alignByBaseline() } ?: Modifier
    Text(label, HLTextRole.rowTitle, besides)
    Box(row?.run { Modifier.alignByBaseline() } ?: Modifier) {
        MenuPicker(label, options, selection, onSelect, title, Modifier.padding(StackedPickerRow.menuInsets), wraps = stacked)
    }
}

// inlined: heroRingsSheet, heroItemsSheet, layoutStore, digestStore, bindable, Picker, hlAnchored: the parts above and MenuPicker
// omitted: SettingsInsightsCustomizationScreen: what the insights show, with that page
// omitted: appIcon, AppIconPickerRow, settings_appicon_failed, settings.dashboard.appIconFailed: another icon of the app needs a second entry in the launcher, which loses its place on the home screen; see AppIconSetting.swift in the map
// omitted: role rowSubtitle 0 of 1: says that another icon could not be set, see above
// inlined: DashboardCustomizationScreen, hlSubpageTitle: SettingsRoute.dashboardCustomization and HLNavigationPage
