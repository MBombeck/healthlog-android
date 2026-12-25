package dev.healthlog.android.screens.settings.sub

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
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
import dev.healthlog.android.designsystem.HLSpace
import dev.healthlog.android.designsystem.HLTextRole
import dev.healthlog.android.designsystem.MenuPicker
import dev.healthlog.android.designsystem.Text
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.screens.settings.WebArea
import dev.healthlog.android.screens.settings.open
import dev.healthlog.android.stores.AppContainer
import dev.healthlog.android.stores.AppearanceMode
import dev.healthlog.android.stores.ComplianceHeatmapWeeks
import dev.healthlog.android.stores.SettingsRoute
import dev.healthlog.android.stores.SettingsStore

/** How the app looks. What the start page shows is set in the browser until that page is here. */
@Composable
fun SettingsDashboardScreen(container: AppContainer, onBack: () -> Unit) = HLNavigationPage(onBack, title = localizedString("Appearance")) {
    val openURL = LocalUriHandler.current
    val openLayout = { openURL.open(WebArea.settingsLayout, container.configuredServer) }
    HLPage {
        SettingsPersonalizationCard(container.settingsStore)
        HLCard(localizedString("settings.appearance.customize.title"), layout = HLCardLayout.rows) {
            HLSettingsActionRow(
                localizedString("settings.appearance.dashboardTiles"), HLSettingsActionRow.Presents.external, Modifier.testTag("settings.dashboard.customizeRow"), action = openLayout,
            )
            HLSettingsActionRow(
                localizedString("settings.appearance.insightsTabs"), HLSettingsActionRow.Presents.push, Modifier.testTag("settings.dashboard.insightsCustomizeRow"),
            ) { container.appRouter.morePath += SettingsRoute.insightsCustomization }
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

// inlined: customizeCard, bindable, Picker: the parts above and MenuPicker
// omitted: showHeroRings, showHeroItems, ScoreRingSelectionSheet, HeroRingsEdit, HeroItemKindSelectionSheet, TodayHomeD, homeD, HeroRingChoice, HeroItemKind, layoutStore, digestStore, featureKeys, DashboardCustomizationScreen, SettingsInsightsCustomizationScreen: what the start page and the insights show, with those pages
// omitted: sheet, hlSheetPresentation, HLSettingsToggleRow, settings_dashboard_scorerowvisible, settings_dashboard_todaycardvisible, settings.dashboard.todayCardVisibleToggle, settings.dashboard.heroRingsRow, settings.dashboard.heroItemsRow, t_score_rings_0647, daily_morning_todo, t_today_highlights_2393, settings_dashboard_herorings_subtitlehome, settings_dashboard_herorings_subtitle, settings_dashboard_asks_subtitle, settings_dashboard_heroitems_subtitle: rows of the same card, with those pages
// omitted: appIcon, AppIconPickerRow, settings_appicon_failed, settings.dashboard.appIconFailed: another icon of the app needs a second entry in the launcher, which loses its place on the home screen; see AppIconSetting.swift in the map
// omitted: role rowSubtitle 0 of 1: says that another icon could not be set, see above
