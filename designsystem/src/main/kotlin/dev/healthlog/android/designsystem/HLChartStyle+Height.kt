package dev.healthlog.android.designsystem

import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.healthlog.android.util.rounded

/** The part a chart plays on its page. Charts of one role have one height on a page, whatever the screen. */
enum class HLChartRole {
    /** The page's one main chart. It grows with the page on a wide window. */
    main,

    /** Every other chart with axes. Always the regular height. */
    side,

    /** The line without axes in a tile or a small card. */
    line,

    /** The course line of a score page. */
    course,
}

/** The share of the visible page height a main chart takes on a wide page. */
const val mainWideShare = 0.4f

/** The tallest a main chart grows. */
val HLChartStyle.mainMaximumHeight: Dp get() = 360.dp

/** The chart width from which a main chart grows with the visible page height. */
val HLChartStyle.mainGrowthMinimumWidth: Dp get() = HLLayout.sideBySideMinimum - HLLayout.pageMargin * 2

/** The course line of a score page: a line without axes, taller than a tile's because it is the card's one content. */
val HLChartStyle.heightCourse: Dp get() = 64.dp

/**
 * How tall a chart in [role] stands. The role decides, never the screen: only
 * the main chart reads [visibleHeight] and [width], and only once its own width
 * reaches [mainGrowthMinimumWidth].
 */
fun HLChartStyle.height(role: HLChartRole = HLChartRole.main, visibleHeight: Dp = Dp.Infinity, width: Dp = 0.dp): Dp = when (role) {
    HLChartRole.main ->
        if (width < mainGrowthMinimumWidth || !visibleHeight.value.isFinite()) {
            heightRegular
        } else {
            (visibleHeight * mainWideShare).value.toDouble().rounded().toFloat().dp.coerceIn(heightRegular, mainMaximumHeight)
        }
    HLChartRole.side -> heightRegular
    HLChartRole.line -> heightCompact
    HLChartRole.course -> heightCourse
}
