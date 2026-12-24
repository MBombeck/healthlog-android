package dev.healthlog.android.designsystem

import androidx.compose.foundation.ScrollState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp

/**
 * `.hlPushedPageHead(_:)`: the head of a page with a large title that lies on a
 * stack: a metric, a lab marker, a nutrient, a night. The back button opens the
 * bar's line anyway, so the page's actions stand in it and the [HLTabHeader]
 * below carries the title alone. Once that has scrolled under the bar, the bar
 * names the page. Named by `pushedHead` of [HLNavigationPage]; a tab root and a
 * page of the Insights pager have no back button and take none of it.
 */
class HLPushedPageHead internal constructor() {
    /** The scrolling of the page under the bar; [HLPage] hands it in. */
    private var scroll by mutableStateOf<ScrollState?>(null)

    @Composable
    internal fun Follows(state: ScrollState) = SideEffect { if (scroll !== state) scroll = state }

    /** Whether the bar has taken over the name. */
    @Composable
    internal fun namesPage(): Boolean {
        val density = LocalDensity.current
        val names by remember(density) { derivedStateOf { barNamesPage(with(density) { (scroll?.value ?: 0).toDp() }) } }
        return names
    }

    companion object {
        /** The title's line under the page's top margin has gone. */
        val titleBottom: Dp = HLLayout.pageTop + HLTabHeaderMetrics.titleLineHeight

        fun barNamesPage(scrolled: Dp): Boolean = scrolled >= titleBottom
    }
}

/** Set by [HLNavigationPage] for its page only, never for one a sheet opens over it. */
internal val LocalHLPushedPageHead = compositionLocalOf<HLPushedPageHead?> { null }

// omitted: HLPushedPageHeadModifier, isPushed, isFront: pushedHead of HLNavigationPage, null where the page is not pushed
// inlined: hlPushedPageHead: pushedHead of HLNavigationPage
