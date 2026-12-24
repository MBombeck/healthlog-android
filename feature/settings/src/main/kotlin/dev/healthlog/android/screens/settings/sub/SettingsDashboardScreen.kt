package dev.healthlog.android.screens.settings.sub

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.testTag
import dev.healthlog.android.designsystem.HLCard
import dev.healthlog.android.designsystem.HLCardLayout
import dev.healthlog.android.designsystem.HLFormPicker
import dev.healthlog.android.designsystem.HLNavigationPage
import dev.healthlog.android.designsystem.HLPage
import dev.healthlog.android.designsystem.HLSettingsActionRow
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.screens.settings.WebArea
import dev.healthlog.android.screens.settings.open
import dev.healthlog.android.stores.AppContainer
import dev.healthlog.android.stores.AppearanceMode
import dev.healthlog.android.stores.ComplianceHeatmapWeeks
import dev.healthlog.android.stores.SettingsStore

/** How the app looks. What the start page and the insights show is set in the browser until those pages are here. */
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
                localizedString("settings.appearance.insightsTabs"), HLSettingsActionRow.Presents.external, Modifier.testTag("settings.dashboard.insightsCustomizeRow"),
                action = openLayout,
            )
        }
    }
}

@Composable
fun SettingsPersonalizationCard(store: SettingsStore) = HLCard(localizedString("Personalization")) {
    HLFormPicker(
        localizedString("settings.dashboard.colorScheme"), store.appearance, { store.appearance = it }, AppearanceMode.entries, Modifier.testTag("settings.dashboard.appearancePicker"),
    ) { localizedString(it.label) }
    HLFormPicker(
        localizedString("Compliance heatmap"), store.complianceHeatmapWeeks, { store.complianceHeatmapWeeks = it }, ComplianceHeatmapWeeks.entries,
        Modifier.testTag("settings.dashboard.complianceHeatmapWeeksPicker"),
    ) { localizedString("%lld weeks", it.rawValue) }
}

// inlined: customizeCard, stackedPickerRow, bindable, Picker: HLFormPicker is the row with a menu
// omitted: showHeroRings, showHeroItems, ScoreRingSelectionSheet, HeroRingsEdit, HeroItemKindSelectionSheet, TodayHomeD, homeD, HeroRingChoice, HeroItemKind, layoutStore, digestStore, featureKeys, DashboardCustomizationScreen, SettingsInsightsCustomizationScreen: what the start page and the insights show, with those pages
// inlined: HLAdaptiveStack, hlText: HLFormPicker
// omitted: sheet, hlSheetPresentation, HLSettingsToggleRow, settings_dashboard_scorerowvisible, settings_dashboard_todaycardvisible, settings.dashboard.todayCardVisibleToggle, settings.dashboard.heroRingsRow, settings.dashboard.heroItemsRow, t_score_rings_0647, daily_morning_todo, t_today_highlights_2393, settings_dashboard_herorings_subtitlehome, settings_dashboard_herorings_subtitle, settings_dashboard_asks_subtitle, settings_dashboard_heroitems_subtitle: rows of the same card, with those pages
// omitted: appIcon, AppIconPickerRow, settings_appicon_failed, settings.dashboard.appIconFailed: another icon of the app needs a second entry in the launcher, which loses its place on the home screen; see AppIconSetting.swift in the map
