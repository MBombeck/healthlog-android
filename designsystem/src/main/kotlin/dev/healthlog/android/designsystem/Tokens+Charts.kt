// Written by port/tokens.py from Tokens+Charts.swift. Do not edit.
package dev.healthlog.android.designsystem

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

object HLChartStyle {
    val lineWidth: Dp = 2.dp
    val pointSize: Dp = 6.dp
    val heightCompact: Dp = 36.dp
    val heightRegular: Dp = 220.dp
}

object HLChartTints {
    val series: Color get() = HLColor.inkGraphite
    val seriesMid: Color get() = HLColor.inkGraphite.opacity(0.7)
    val seriesLow: Color get() = HLColor.inkGraphite.opacity(0.4)
    val thresholdHigh: Color get() = HLColor.statusBad
    val thresholdLow: Color get() = HLColor.statusOK
}

object HLChartGrid {
    const val lineOpacity = 0.1f
    val lineWidth: Dp = 0.5.dp
    const val labelOpacity = 0.4f
    val thresholdDash: List<Dp> = listOf(4.dp, 3.dp)
    val thresholdWidth: Dp = 1.5.dp
    val tileSeriesWidth: Dp = HLChartStyle.lineWidth
}
