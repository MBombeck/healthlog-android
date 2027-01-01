package dev.healthlog.android.designsystem

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyItemScope
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp

/**
 * A page like [HLPage] whose elements are made as they come into view, for the
 * few lists with hundreds of rows. [spacing] stands between two elements.
 *
 * A lazy list holds on to the element it shows first, so what comes in above it
 * later, a card or a new row, stays out of sight. The first element here is an
 * empty one that never changes: a page that stands at its top stays there.
 */
@Composable
fun HLLazyPage(modifier: Modifier = Modifier, state: LazyListState = rememberLazyListState(), spacing: Dp = 0.dp, content: LazyListScope.() -> Unit) {
    val safeArea = LocalSafeAreaInsets.current
    val page = HLPage.insets
    Box(modifier.fillMaxSize().hlGlassSource().hlScreenBackground()) {
        CompositionLocalProvider(LocalHLGlassState provides null, LocalHlContainerGap provides HLContainerGap(before = spacing, after = 0.dp)) {
            LazyColumn(
                Modifier.imePadding().fillMaxSize().scrollDismissesKeyboard(), state,
                contentPadding = remember(safeArea, page, spacing) { SummedPadding(safeArea, page, spacing) },
                verticalArrangement = Arrangement.spacedBy(spacing),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                item(key = TOP) { Spacer(Modifier) }
                content()
            }
        }
    }
}

private const val TOP = "HLLazyPage.top"

/** Both together without the gap after the empty first element, asked for in the layout: a banner that pushes the page down does not compose it again in every frame. */
private class SummedPadding(private val outer: PaddingValues, private val inner: PaddingValues, private val spacing: Dp) : PaddingValues {
    override fun calculateTopPadding() = (outer.calculateTopPadding() + inner.calculateTopPadding() - spacing).coerceAtLeast(0.dp)
    override fun calculateBottomPadding() = outer.calculateBottomPadding() + inner.calculateBottomPadding()
    override fun calculateLeftPadding(layoutDirection: LayoutDirection) = inner.calculateLeftPadding(layoutDirection)
    override fun calculateRightPadding(layoutDirection: LayoutDirection) = inner.calculateRightPadding(layoutDirection)
}

/**
 * `List { Section { ForEach } }` with one section like the one of a [HLForm].
 * [above] is the search field, which scrolls with the rows.
 */
@Composable
fun <Item : Any> HLFormList(items: List<Item>, key: (Item) -> Any, modifier: Modifier = Modifier, above: (@Composable () -> Unit)? = null, row: @Composable (Item) -> Unit) =
    HLLazyPage(modifier) {
        if (above != null) item(key = "above") { HLLazyBlock(Modifier.padding(bottom = HLLayout.cardGap)) { above() } }
        hlSection(items, key = key, row = row)
    }

/** One section of a lazy list: its header, and its rows on one card. The keys of [items] have to differ over the whole list. */
fun <Item : Any> LazyListScope.hlSection(items: List<Item>, key: (Item) -> Any, headerKey: Any? = null, header: (@Composable () -> Unit)? = null, row: @Composable (Item) -> Unit) {
    if (header != null) item(key = headerKey, contentType = "header") { HLLazyBlock(Modifier.glides(this)) { header() } }
    itemsIndexed(items, key = { _, item -> key(item) }, contentType = { _, _ -> "row" }) { index, item ->
        val top = if (index == 0) HLFormRowMetrics.sectionRadius else 0.dp
        val bottom = if (index == items.lastIndex) HLFormRowMetrics.sectionRadius else 0.dp
        Box(
            Modifier
                .glides(this)
                .widthIn(max = HLLayout.readableWidth)
                .fillMaxWidth()
                .background(HLSurface.secondary, RoundedCornerShape(topStart = top, topEnd = top, bottomStart = bottom, bottomEnd = bottom))
                .heightIn(min = HLLayout.rowPitch)
                .padding(HLFormRowMetrics.insets),
            Alignment.CenterStart,
        ) { row(item) }
    }
}

/** As in a `List`: a row that comes or goes fades, the others glide to their new place. */
@Composable
private fun Modifier.glides(item: LazyItemScope): Modifier {
    if (LocalAccessibilityReduceMotion.current) return this
    return with(item) { animateItem(fadeInSpec = HLMotion.smooth(), placementSpec = HLMotion.smooth(), fadeOutSpec = HLMotion.smooth()) }
}

/** What stands in a lazy list without a row's surface, as wide as the cards. */
@Composable
fun HLLazyBlock(modifier: Modifier = Modifier, content: @Composable () -> Unit) = Box(modifier.widthIn(max = HLLayout.readableWidth).fillMaxWidth()) { content() }
