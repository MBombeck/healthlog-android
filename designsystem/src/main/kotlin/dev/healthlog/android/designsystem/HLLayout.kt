// Written by port/tokens.py from HLLayout.swift. Do not edit.
package dev.healthlog.android.designsystem

import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.times

object HLLayout {
    val pageMargin: Dp = 16.dp
    val readableWidth: Dp = 720.dp
    val sideBySideMinimum: Dp = 736.dp
    val todayTilesFirstMinimum: Dp = sideBySideMinimum
    val tileMaxWidth: Dp = 320.dp
    val actionMaxWidth: Dp = 320.dp
    val pageTop: Dp = 12.dp
    val pageBottom: Dp = 32.dp
    val cardGap: Dp = 16.dp
    val tileGap: Dp = cardGap
    val statCellGap: Dp = 8.dp
    val statCellMinWidth: Dp = 52.dp
    val statCellWideMinWidth: Dp = 120.dp
    val statCellWideLargeTypeMinWidth: Dp = 150.dp
    val sectionGapBefore: Dp = 24.dp
    val sectionGapAfter: Dp = 8.dp
    val cardInset: Dp = 16.dp
    val rowMinHeight: Dp = 44.dp
    val rowGap: Dp = 12.dp
    val rowSpacing: Dp = 16.dp
    val rowPitch: Dp = rowMinHeight + rowSpacing
    val rowCardInsetVertical: Dp = rowSpacing / 2
    val homeCardHeadingGap: Dp = 12.dp
    val homeRowSpacing: Dp = 12.dp
    val buttonHeight: Dp = 48.dp
    val onboardingButtonHeight: Dp = 56.dp
    val buttonGap: Dp = 8.dp
    val iconButton: Dp = 44.dp
    val rowIcon: Dp = 26.dp
    val rowIconGlyph: Dp = 13.dp
    val chipHeight: Dp = 32.dp
    val heroSide: Dp = 360.dp
    val heroShortSide: Dp = 320.dp
    val heroShortWindow: Dp = 700.dp
    val module: Dp = 300.dp
    val paneGap: Dp = 2 * pageMargin
    val pairMinimum: Dp = moduleRun(2)
    val tripleMinimum: Dp = moduleRun(3)
    val quadMinimum: Dp = moduleRun(4)
    val surfaceMaxWidth: Dp = quadMinimum
    val onboardingColumnWidth: Dp = 540.dp
    // omitted: sidebarWidth: the sidebar of a wide iPad window, one column here
    // omitted: sidebarBesideMinimum: see sidebarWidth
    // omitted: pageInsets: PaddingValues in HLLayout+Insets.kt
}
