package dev.healthlog.android.designsystem

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.times
import kotlin.math.floor

/** Page insets as one value. The measures themselves are generated: HLLayout.kt. */
val HLLayout.pageInsets: PaddingValues
    get() = PaddingValues(start = pageMargin, top = pageTop, end = pageMargin, bottom = pageBottom)

/** The side of a hero figure in a window [windowHeight] high, bars included. Not measured yet (0) it is [HLLayout.heroSide]. */
fun HLLayout.heroSide(windowHeight: Dp): Dp = if (windowHeight > 0.dp && windowHeight < heroShortWindow) heroShortSide else heroSide

/** The width of [count] modules side by side with the card gap between. */
fun HLLayout.moduleRun(count: Int): Dp {
    val modules = maxOf(1, count)
    return modules * module + (modules - 1) * cardGap
}

/** The stage of the module grid at [width], the width the element is given, never the window's: as many modules as fit with the card gap between them. */
fun HLLayout.stage(width: Dp): HLLayoutStage {
    if (!width.value.isFinite() || width <= 0.dp) return HLLayoutStage.single
    val fitting = floor((width + cardGap) / (module + cardGap)).toInt()
    return HLLayoutStage.entries[fitting.coerceIn(1, HLLayoutStage.quad.modules) - 1]
}

/** The stage at a text size: from the first accessibility size on at most [HLLayoutStage.pair], from AX3 on [HLLayoutStage.single]. */
fun HLLayout.stage(width: Dp, dynamicTypeSize: DynamicTypeSize): HLLayoutStage = when {
    dynamicTypeSize >= DynamicTypeSize.accessibility3 -> HLLayoutStage.single
    dynamicTypeSize.isAccessibilitySize -> minOf(stage(width), HLLayoutStage.pair)
    else -> stage(width)
}

/**
 * The widest an action of a card or a bottom bar grows on a page whose content
 * gets [pageContentWidth]: [HLLayout.actionMaxWidth] from two modules on, no
 * limit on a phone-wide page, at AX3 and above, and where no page says its
 * width. The page decides, never the card, so the buttons of two cards on one
 * page are always equal.
 */
fun HLLayout.actionWidthLimit(pageContentWidth: Dp?, dynamicTypeSize: DynamicTypeSize = DynamicTypeSize.large): Dp? =
    if (pageContentWidth == null || stage(pageContentWidth, dynamicTypeSize) < HLLayoutStage.pair) null else actionMaxWidth

// omitted: HLColumnWidth, minimum, ideal, maximum: the sidebar of a wide iPad window, one column here

/** How many modules of the grid fit the width an element is given ([stage]). How many tiles stand in a row is the grid's own rule. */
enum class HLLayoutStage {
    /** One column: every phone upright. */
    single,

    /** Two modules. */
    pair,
    triple,
    quad,
    ;

    /** The number of modules side by side. */
    val modules: Int get() = ordinal + 1

    /** The narrowest width that reaches this stage. */
    val minimumWidth: Dp get() = if (this == single) 0.dp else HLLayout.moduleRun(modules)
}
