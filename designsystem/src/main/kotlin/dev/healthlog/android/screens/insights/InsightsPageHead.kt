package dev.healthlog.android.screens.insights

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.isTraversalGroup
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.traversalIndex
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.healthlog.android.designsystem.HLLayout
import dev.healthlog.android.designsystem.HLNavigationPage
import dev.healthlog.android.designsystem.HLPageWidth
import dev.healthlog.android.designsystem.HLSpace
import dev.healthlog.android.designsystem.HLSurface
import dev.healthlog.android.designsystem.LocalSafeAreaInsets
import dev.healthlog.android.designsystem.SafeArea
import kotlin.math.abs

/** The heights of the fixed top of the insights: the head of the active page and, under it, the strip. */
@Stable
class InsightsChromeMetrics {
    /** With the room of the status bar over it. */
    var headHeight: Dp by mutableStateOf(0.dp)
        private set

    /** The room every page leaves under its head. */
    var stripHeight: Dp by mutableStateOf(0.dp)
        private set

    /** How wide the active page grows; the strip runs over the same column. */
    var pageWidth: HLPageWidth by mutableStateOf(HLPageWidth.readable)
        private set

    fun reportHead(height: Dp) {
        if (abs(height.value - headHeight.value) > tolerance) headHeight = height
    }

    fun reportStrip(height: Dp) {
        if (abs(height.value - stripHeight.value) > tolerance) stripHeight = height
    }

    fun report(pageWidth: HLPageWidth) {
        this.pageWidth = pageWidth
    }

    private companion object {
        /** Below this it is rounding, not a new height. */
        const val tolerance = 0.5f
    }
}

/** Set around a page of the pager, null on one that was pushed. */
val LocalInsightsChrome = compositionLocalOf<InsightsChromeMetrics?> { null }

/** Whether the page around is the one the pager shows. */
val LocalInsightsPageIsActive = compositionLocalOf { false }

/** `insightsInPager`: the page heads itself only outside the pager. */
val insightsInPager: Boolean
    @Composable get() = LocalInsightsChrome.current != null

/**
 * One page of the insights. Pushed, it stands under its bar and draws [head] as
 * the first part of its own content. In the pager the head stands fixed over
 * the room of the strip, and the content scrolls under both.
 */
@Composable
fun InsightsPageHead(
    onBack: (() -> Unit)?,
    head: @Composable () -> Unit,
    width: HLPageWidth = HLPageWidth.readable,
    pushedHead: String? = null,
    content: @Composable () -> Unit,
) {
    val chrome = LocalInsightsChrome.current ?: return HLNavigationPage(onBack, pushedHead = pushedHead, content = content)
    HLNavigationPage(onBack = null) {
        Column(Modifier.fillMaxSize()) {
            PinnedHead(chrome, width, head)
            Box(Modifier.weight(1f)) { SafeArea(top = 0.dp, content = content) }
        }
    }
}

@Composable
private fun PinnedHead(chrome: InsightsChromeMetrics, width: HLPageWidth, head: @Composable () -> Unit) {
    val isActive = LocalInsightsPageIsActive.current
    val density = LocalDensity.current
    var height by remember { mutableStateOf(0.dp) }
    LaunchedEffect(isActive, height, width) {
        if (!isActive || height == 0.dp) return@LaunchedEffect
        chrome.reportHead(height)
        chrome.report(pageWidth = width)
    }
    Column(Modifier.fillMaxWidth().background(HLSurface.primary).semantics { isTraversalGroup = true; traversalIndex = -1f }) {
        Box(
            Modifier
                .fillMaxWidth()
                .onSizeChanged { height = with(density) { it.height.toDp() } }
                .padding(top = LocalSafeAreaInsets.current.calculateTopPadding() + HLLayout.pageTop, start = HLLayout.pageMargin, end = HLLayout.pageMargin, bottom = HLSpace.sm),
            Alignment.TopCenter,
        ) { Box(Modifier.widthIn(max = width.maximumContentWidth).fillMaxWidth()) { head() } }
        Spacer(Modifier.height(chrome.stripHeight))
    }
}

// inlined: insightsPageHead, InsightsPageHeadModifier, InsightsPinnedHead, InsightsStripRoom: InsightsPageHead and PinnedHead
// inlined: InsightsChromeStrip: InsightsContainerScreen.kt, over the pager
// inlined: context, pager, InsightsPinnedHead, InsightsStripRoom: PinnedHead and LocalInsightsChrome
// inlined: InsightsPinnedStrip: InsightsMetricTabStrip.kt in :feature:home
// omitted: easeInOut 0.2: the head stands still while the pages move under it
