package dev.healthlog.android.screens.charts

import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.healthlog.android.designsystem.HLChartStyle
import dev.healthlog.android.designsystem.HLLayout
import dev.healthlog.android.util.rounded

// The scales themselves are in :core.

/** The fixed height on the phone; in a wide window two fifths of what is visible. */
object MetricChartHeight {
    const val wideShare = 0.4f

    fun height(visibleHeight: Dp, width: Dp): Dp {
        if (width < HLLayout.sideBySideMinimum - HLLayout.pageMargin * 2) return HLChartStyle.heightRegular
        return maxOf(HLChartStyle.heightRegular, (visibleHeight * wideShare).value.toDouble().rounded().toFloat().dp)
    }
}
