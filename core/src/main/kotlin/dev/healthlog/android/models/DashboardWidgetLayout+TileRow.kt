package dev.healthlog.android.models

/** Opens or closes "All values". */
fun DashboardWidgetLayout.settingTilesExpanded(expanded: Boolean): DashboardWidgetLayout = changing(tilesExpanded = expanded)

/** Only an explicit true opens it. */
val DashboardWidgetLayout.resolvedTilesExpanded: Boolean
    get() = tilesExpanded == true

/** Pins a tile to the row, or takes the pin away. An unknown id changes nothing. */
fun DashboardWidgetLayout.settingRowPinned(forId: String, pinned: Boolean): DashboardWidgetLayout {
    if (widgets.none { it.id == forId }) return this
    return changing(widgets = widgets.map { if (it.id == forId) it.copy(pinned = pinned) else it })
}

val DashboardWidgetLayout.rowPinnedIds: Set<String>
    get() = widgets.filter { it.isRowPinned }.map { it.id }.toSet()
