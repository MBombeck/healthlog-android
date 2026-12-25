package dev.healthlog.android.screens.dashboard

import androidx.compose.foundation.layout.offset
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.healthlog.android.designsystem.DynamicTypeSize
import dev.healthlog.android.designsystem.HLAdaptiveGrid
import dev.healthlog.android.designsystem.HLTileRole
import dev.healthlog.android.models.DashboardWidgetConfig
import dev.healthlog.android.models.DashboardWidgetId
import dev.healthlog.android.models.MetricKind
import kotlin.math.floor

/**
 * The one row of tiles: as many as the server's rule fits into the width, the
 * rest behind "All values". Which come first, the server decides. Without its
 * order every tile stands in the saved one.
 */
object DashboardTileRow {
    val ruleTileWidth: Dp = HLTileRole.metric.minimumWidth
    val ruleGap: Dp = 12.dp

    /** Two narrow tiles side by side on a phone, never one alone. */
    const val ruleMinimumColumns = 2
    val ruleMaximumColumns: Int = HLTileRole.metric.maximumColumns

    fun serverColumns(width: Dp): Int =
        floor((width + ruleGap) / (ruleTileWidth + ruleGap)).toInt().coerceIn(ruleMinimumColumns, ruleMaximumColumns)

    /** The tiles in the closed row. Fewer at the accessibility sizes; an odd count only where there is room for it. */
    fun capacity(width: Dp?, dynamicTypeSize: DynamicTypeSize): Int {
        val measured = width?.takeIf { it > 0.dp }
        var columns = measured?.let(::serverColumns) ?: ruleMinimumColumns
        if (measured != null && measured < HLAdaptiveGrid.oddRowMinimumWidth && columns > ruleMinimumColumns && columns % 2 != 0) columns -= 1
        return minOf(columns, HLAdaptiveGrid.maximumColumns(ruleMaximumColumns, at = dynamicTypeSize)).coerceAtLeast(1)
    }

    fun rowColumns(capacity: Int, count: Int): Int = minOf(capacity, count).coerceAtLeast(1)

    /**
     * [items] in the row's order: what this phone has pinned, then the server's
     * order, then whatever it does not name yet as saved. Null: as they come.
     */
    fun <Item> ordered(items: List<Item>, widgetId: (Item) -> String?, serverOrder: List<String>?, pinnedIds: Set<String> = emptySet()): List<Item> {
        if (serverOrder == null) return items
        val rank = serverOrder.distinct().withIndex().associate { it.value to it.index }
        // Both sorts are stable, the saved order decides a tie.
        return items.sortedWith(
            compareBy<Item> { if (widgetId(it) in pinnedIds) 0 else 1 }.thenBy { rank[widgetId(it)] ?: Int.MAX_VALUE },
        )
    }

    /** Only the row of server 1.50 has a pin; with a saved order the switch would spring back. */
    fun offersRowPin(shape: Shape, savedTileOrder: Boolean): Boolean = shape != Shape.everyTile && !savedTileOrder

    fun livePinnedIds(pinnedIds: Set<String>, savedTileOrder: Boolean): Set<String> = if (savedTileOrder) emptySet() else pinnedIds

    fun shownCount(count: Int, capacity: Int, expanded: Boolean): Int = if (expanded) count else minOf(count, capacity.coerceAtLeast(1))

    /** Only the plain row stops at its capacity. */
    fun <Item> shownTiles(items: List<Item>, shape: Shape, capacity: Int, expanded: Boolean): List<Item> =
        if (shape == Shape.row) items.take(shownCount(items.size, capacity, expanded)) else items

    enum class Shape {
        /** Every tile with its chart, in the saved order. */
        everyTile,

        /** One row, the rest behind "All values". */
        row,

        /** Every tile in the columns of the row, and the chosen charts below. */
        rowAndCharts,
    }

    fun shape(hasServerOrder: Boolean, homeD: Boolean): Shape = when {
        homeD -> Shape.rowAndCharts
        hasServerOrder -> Shape.row
        else -> Shape.everyTile
    }

    /** Null: the grid of tiles with their charts. */
    fun gridColumns(shape: Shape, capacity: Int, shownCount: Int, expanded: Boolean): Int? = when (shape) {
        Shape.everyTile -> null
        Shape.rowAndCharts -> wrappingColumns(capacity, shownCount)
        Shape.row -> if (expanded) null else rowColumns(capacity, shownCount)
    }

    /** The columns of the row, one fewer where that closes the last line. */
    fun wrappingColumns(capacity: Int, count: Int): Int {
        val base = rowColumns(capacity, count)
        return if (count <= base) base else HLAdaptiveGrid.closingColumns(base = base, count = count, fitting = base, oddAllowed = base % 2 != 0)
    }

    fun offersAllValues(shape: Shape): Boolean = shape == Shape.row

    /** Only while some tile does not fit. */
    fun offersAllValues(count: Int, capacity: Int): Boolean = count > capacity.coerceAtLeast(1)
}

/** The charts below the tiles: whatever the layout shows as a chart and has data, in its own order. */
object DashboardHomeCharts {
    /** [offset] puts a second chart of a widget behind its first. */
    data class Entry(val widgetId: String, val kind: MetricKind, val offset: Double)

    val catalogue: List<Entry> = listOf(
        Entry(DashboardWidgetId.weight, MetricKind.weight, 0.0),
        Entry(DashboardWidgetId.weight, MetricKind.bmi, 0.5),
        Entry(DashboardWidgetId.bp, MetricKind.bloodPressure, 0.0),
        Entry(DashboardWidgetId.pulse, MetricKind.pulse, 0.0),
        Entry(DashboardWidgetId.bodyFat, MetricKind.bodyFat, 0.0),
        Entry(DashboardWidgetId.mood, MetricKind.mood, 0.0),
        Entry(DashboardWidgetId.sleep, MetricKind.sleep, 0.0),
        Entry(DashboardWidgetId.steps, MetricKind.steps, 0.0),
    )

    /** [available]: what has data, by the kind that owns its place. The BMI needs the weight as well. */
    fun <Item> ordered(widgets: List<DashboardWidgetConfig>, available: Map<MetricKind, Item>): List<Item> {
        val rows = widgets.distinctBy { it.id }.associateBy { it.id }
        return catalogue.mapNotNull { entry ->
            val row = rows[entry.widgetId]?.takeIf { it.visible } ?: return@mapNotNull null
            val item = available[entry.kind] ?: return@mapNotNull null
            if (entry.kind == MetricKind.bmi && available[MetricKind.weight] == null) null else (row.order + entry.offset) to item
        }.sortedBy { it.first }.map { it.second }
    }
}

// omitted: rowGrid: a number of columns, the grid stands in the host
// inlined: key, SortKey, Placed: the stable sort of Kotlin
