package dev.healthlog.android.screens.dashboard

import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.healthlog.android.designsystem.DynamicTypeSize
import dev.healthlog.android.designsystem.HLAdaptiveGrid
import dev.healthlog.android.designsystem.HLLayout
import dev.healthlog.android.designsystem.HLTileRole

/**
 * How the start page stands. One column at every width: the read of the day
 * with its cards, then the tiles.
 */
object TodayLayout {
    /** A tile of the open grid is a card with its course. */
    val tileRole: HLTileRole = HLTileRole.history
    val tileMinimumWidth: Dp = tileRole.minimumWidth
    val tileMaximumColumns: Int = tileRole.maximumColumns

    /** The widest the words, the facts and the ring of the hero grow. */
    val heroReadMaximumWidth: Dp = HLLayout.readableWidth
    fun heroReadWidth(contentWidth: Dp): Dp = minOf(maxOf(0.dp, contentWidth), heroReadMaximumWidth)

    const val standardLeadLines = 3

    /** Whether the card with the ring of the doses shows: its tile is on, the hero does not name the medications, and there is something to count. */
    fun showsCompliance(medicationsVisible: Boolean, heroNamesMedications: Boolean, scheduledToday: Int, takenToday: Int, hasHistory: Boolean): Boolean =
        medicationsVisible && !heroNamesMedications && (scheduledToday > 0 || takenToday > 0 || hasHistory)

    fun tileColumns(contentWidth: Dp, dynamicTypeSize: DynamicTypeSize = DynamicTypeSize.large): Int =
        HLAdaptiveGrid.columns(contentWidth, tileMinimumWidth, HLAdaptiveGrid.maximumColumns(tileMaximumColumns, dynamicTypeSize), HLLayout.tileGap)

    /** The sentence of the day is never cut in the middle of a thought; the card grows with it. */
    fun leadLineLimit(isAccessibilitySize: Boolean): Int? = null

    /** Whether the facts and the ring stand on top of each other. */
    fun stacksRead(size: DynamicTypeSize): Boolean = TodayHeroReadLayout.stacks(size)
}
// omitted: Order, dayFirst, tilesFirst, order: from 736 points on the iPad shows the tiles first; a phone never gets there
// omitted: isShortWindow, shortWindowHeight, shortWindowHeroHeight, shortWindowLeadLines, shortWindowMinimumWidth: the folded iPhone Duo and the windows of the iPad
// omitted: showsAppleHealthCards: the connection to the health data has its own card here, see SetupCardHost
// omitted: tileGrid, textSizedGrid, contentWidth: the grid measures itself; tileColumns says its columns
