package dev.healthlog.android.screens.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.key
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import dev.healthlog.android.designsystem.HLDeleteAction
import dev.healthlog.android.designsystem.HLDeleteButton
import dev.healthlog.android.designsystem.HLEmptyNote
import dev.healthlog.android.designsystem.HLForm
import dev.healthlog.android.designsystem.HLNavigationPage
import dev.healthlog.android.designsystem.HLReorderableRows
import dev.healthlog.android.designsystem.HLRow
import dev.healthlog.android.designsystem.HLRowAccessory
import dev.healthlog.android.designsystem.HLRowGlyph
import dev.healthlog.android.designsystem.HLRowMetrics
import dev.healthlog.android.designsystem.HLSectionHeader
import dev.healthlog.android.designsystem.HlErrorBannerOverlay
import dev.healthlog.android.designsystem.Section
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.models.DashboardWidgetConfig
import dev.healthlog.android.models.DashboardWidgetId
import dev.healthlog.android.models.DashboardWidgetLayout
import dev.healthlog.android.models.descriptor
import dev.healthlog.android.stores.AppContainer
import dev.healthlog.android.stores.DashboardLayoutStore
import dev.healthlog.android.util.Task
import dev.healthlog.android.util.localized

/** The tiles of the start page: what stands there in its order, each with a switch and a handle, then what is hidden. A change is kept at once and goes back when the server refuses. */
@Composable
fun DashboardCustomizationScreen(container: AppContainer, onBack: () -> Unit) {
    val store = container.overview.dashboardLayoutStore
    val scroll = rememberScrollState()
    LaunchedEffect(Unit) { store.load() }
    HLNavigationPage(onBack, title = localizedString("dashboard.customize.screenTitle")) {
        HlErrorBannerOverlay(store.error, retry = { Task { store.refresh() } }) {
            SettingsRefresh({ store.refresh() }) {
                HLForm(Modifier.testTag("dashboard.customize.list"), scroll) {
                    val visible = DashboardCustomizationScreen.visible(store.layout)
                    if (visible.isEmpty()) {
                        Section(header = { HLSectionHeader(localizedString("Pinned")) }) {
                            HLEmptyNote(localizedString("No tiles active. Enable tiles below to see them on the dashboard."))
                        }
                    } else {
                        // The rows bring the surface of a section themselves.
                        Column {
                            HLSectionHeader(localizedString("Pinned"))
                            HLReorderableRows(visible, key = { it.id }, onMove = { moved -> Task { store.reorder(DashboardCustomizationScreen.moved(store.layout, moved.map { it.id })) } }, scroll = scroll) { _, row, handle ->
                                CustomizationRow(row, isVisible = true, store, handle)
                            }
                        }
                    }
                    val hidden = DashboardCustomizationScreen.hidden(store.layout)
                    if (hidden.isNotEmpty()) {
                        Section(header = { HLSectionHeader(localizedString("Hidden")) }) {
                            for (row in hidden) key(row.id) { CustomizationRow(row, isVisible = false, store) }
                        }
                    }
                    Section {
                        HLDeleteButton(
                            HLDeleteButton.Form.row,
                            // It throws away an order of one's own, so it asks, with the word of the act.
                            HLDeleteAction.confirmed(localizedString("Reset to defaults?"), word = localizedString("Reset"), symbol = "arrow.uturn.backward") { store.resetToDefaults() },
                            Modifier.testTag("dashboard.customize.reset"),
                            title = localizedString("Reset to default"),
                        )
                    }
                }
            }
        }
    }
}

object DashboardCustomizationScreen {
    /** Only what stands on the start page of the app has a row. The rest of the list belongs to the web and stays as it is. */
    private fun hasHomeSurface(id: String): Boolean = DashboardWidgetId.metricKind(forId = id) != null || id == DashboardWidgetId.medications

    internal fun visible(layout: DashboardWidgetLayout): List<DashboardWidgetConfig> = layout.visibleTiles.filter { hasHomeSurface(it.id) }

    internal fun hidden(layout: DashboardWidgetLayout): List<DashboardWidgetConfig> =
        layout.widgets.filter { !it.effectiveTileVisible && hasHomeSurface(it.id) }.sortedBy { it.order }

    /** The whole order after the rows shown here were moved: everything without a row, and every hidden one, keeps its place. */
    internal fun moved(layout: DashboardWidgetLayout, displayed: List<String>): List<String> {
        val rearranged = displayed.iterator()
        return layout.widgets.sortedBy { it.order }.map { if (it.id in displayed) rearranged.next() else it.id }
    }

    /** Never the id of a widget itself: one a later server brings has a neutral name. */
    fun displayName(`for`: String): String = DashboardWidgetId.metricKind(forId = `for`)?.descriptor?.title ?: localized(
        when (`for`) {
            DashboardWidgetId.mood -> "Mood"
            DashboardWidgetId.medications -> "Medications"
            DashboardWidgetId.bpInTarget -> "Blood pressure in range"
            DashboardWidgetId.achievements -> "dashboard.widget.achievements.title"
            DashboardWidgetId.vo2Max -> "dashboard.widget.vo2Max.title"
            else -> "home.widget.unknown.title"
        },
    )

    /** Only where the title does not say what the tile holds. */
    internal fun secondaryHint(`for`: String): String? = when (`for`) {
        DashboardWidgetId.vo2Max -> "dashboard.widget.vo2Max.subtitle"
        DashboardWidgetId.medications -> "Today's intake compliance"
        else -> null
    }

    internal fun symbol(`for`: String): String = DashboardWidgetId.metricKind(forId = `for`)?.descriptor?.sfSymbol ?: "pills.fill"
}

@Composable
private fun CustomizationRow(row: DashboardWidgetConfig, isVisible: Boolean, store: DashboardLayoutStore, handle: @Composable () -> Unit = {}) =
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(HLRowMetrics.gap)) {
        HLRow(
            DashboardCustomizationScreen.displayName(row.id),
            Modifier.weight(1f).testTag("dashboard.customize.${row.id}"),
            detail = DashboardCustomizationScreen.secondaryHint(row.id)?.let { localizedString(it) },
            accessory = HLRowAccessory.Toggle(isVisible) { Task { store.toggleTileVisible(row.id) } },
            leading = { HLRowGlyph(DashboardCustomizationScreen.symbol(row.id)) },
        )
        handle()
    }

// inlined: visibleSection, hiddenSection, footerSection, resetAction, customizationRow, moveVisible: the parts above
// inlined: nonMetricSymbol: the medications are the only row without a metric
// omitted: accessibilityValue, accessibilityHint, dashboard.customize.visible.value: the switch of the row says on and off by itself
// inlined: refresh, ErrorBanner, hlRefresh: SettingsRefresh and HlErrorBannerOverlay
// omitted: t_toggle_the_switch_to_change_visibility_513b: TalkBack says by itself what a switch does
