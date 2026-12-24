package dev.healthlog.android.models

// What the app holds and what it sends are two layouts: the server keeps every
// preference a PUT leaves out, so a save sends the widgets and only the
// preference it changed.

/** A copy with the named changes. Null means "as it is", the token included. */
internal fun DashboardWidgetLayout.changing(
    widgets: List<DashboardWidgetConfig>? = null,
    selectedScoreRings: List<String>? = null,
    heroRingOrder: List<String>? = null,
    enabledHeroItemKinds: List<String>? = null,
    todayCardVisible: Boolean? = null,
    tilesExpanded: Boolean? = null,
): DashboardWidgetLayout = copy(
    widgets = widgets ?: this.widgets,
    selectedScoreRings = selectedScoreRings ?: this.selectedScoreRings,
    heroRingOrder = heroRingOrder ?: this.heroRingOrder,
    enabledHeroItemKinds = enabledHeroItemKinds ?: this.enabledHeroItemKinds,
    todayCardVisible = todayCardVisible ?: this.todayCardVisible,
    tilesExpanded = tilesExpanded ?: this.tilesExpanded,
)

/**
 * The body of a PUT: version, widgets and the named preferences. A server that
 * keeps the order of a hidden tile itself also keeps the pins, so there they
 * go out only when a pin was changed.
 */
fun DashboardWidgetLayout.wireBody(
    sending: Set<DashboardWidgetLayout.Preference> = emptySet(),
    sendsRowPins: Boolean = !ServerFeatureKeys.isOpen(ServerFeatureKey.dashboardSavedTileOrder),
): DashboardWidgetLayout = DashboardWidgetLayout(
    version = version,
    widgets = if (sendsRowPins) widgets else widgets.map { it.copy(pinned = null) },
    selectedScoreRings = selectedScoreRings.takeIf { DashboardWidgetLayout.Preference.selectedScoreRings in sending },
    heroRingOrder = heroRingOrder.takeIf { DashboardWidgetLayout.Preference.heroRingOrder in sending },
    enabledHeroItemKinds = enabledHeroItemKinds.takeIf { DashboardWidgetLayout.Preference.enabledHeroItemKinds in sending },
    todayCardVisible = todayCardVisible.takeIf { DashboardWidgetLayout.Preference.todayCardVisible in sending },
    tilesExpanded = tilesExpanded.takeIf { DashboardWidgetLayout.Preference.tilesExpanded in sending },
)
