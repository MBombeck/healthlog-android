package dev.healthlog.android.screens.insights

import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import dev.healthlog.android.designsystem.HLLayout
import dev.healthlog.android.designsystem.HLPageWidth
import dev.healthlog.android.designsystem.HLSpace
import dev.healthlog.android.designsystem.HLSurface
import dev.healthlog.android.designsystem.hlAnimation
import dev.healthlog.android.designsystem.opacity
import kotlin.math.roundToInt

object InsightsStripLayout {
    /** The widest the strip runs: the column of the page under it and a margin on each side. */
    fun maximumWidth(`for`: HLPageWidth): Dp = `for`.maximumContentWidth + HLLayout.pageMargin * 2
}

/** The one strip of the tab: under the head of the active page, over all pages. Below it the background fades into the page. */
@Composable
fun InsightsPinnedStrip(chrome: InsightsChromeMetrics, modifier: Modifier = Modifier, strip: @Composable () -> Unit) {
    val density = LocalDensity.current
    // A page with a taller head moves the strip, it does not make it jump.
    val top by animateDpAsState(chrome.headHeight, hlAnimation(tween(200)), label = "strip")
    val surface = HLSurface.primary
    Column(modifier.fillMaxWidth().offset { IntOffset(0, top.toPx().roundToInt()) }) {
        Box(Modifier.fillMaxWidth().background(surface).onSizeChanged { chrome.reportStrip(with(density) { it.height.toDp() }) }, Alignment.TopCenter) {
            Box(Modifier.widthIn(max = InsightsStripLayout.maximumWidth(chrome.pageWidth)).fillMaxWidth().animateContentSize(hlAnimation(tween(200))).clipToBounds()) { strip() }
        }
        Box(Modifier.fillMaxWidth().height(HLSpace.md).background(Brush.verticalGradient(listOf(surface, surface.opacity(0.0)))))
    }
}

// inlined: insightsPageIsActive, insightsInPager: LocalInsightsPageIsActive and insightsInPager in InsightsPageHead.kt
// inlined: insightsPageRetapSignal, InsightsPageScrollReset, resetDelay: InsightsPagerPage in InsightsContainerScreen.kt, through LocalScrollsToTop
// inlined: InsightsForegroundReload: InsightsMetricLoadTask.kt
// inlined: InsightsStripContext, InsightsContextStrip: the arguments of InsightsMetricTabStrip
// omitted: isAtTop: a page that stands at its top already does not move
// omitted: InsightsStripLayout.width, fadeLength: the strip starts at the page margin at every width
