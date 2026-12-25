package dev.healthlog.android.designsystem

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * A page like [HLPage] whose elements are made as they come into view, for the
 * few lists with hundreds of rows. [spacing] stands between two elements.
 */
@Composable
fun HLLazyPage(modifier: Modifier = Modifier, state: LazyListState = rememberLazyListState(), spacing: Dp = 0.dp, content: LazyListScope.() -> Unit) {
    val safeArea = LocalSafeAreaInsets.current
    val page = HLPage.insets
    val direction = LocalLayoutDirection.current
    Box(modifier.fillMaxSize().hlGlassSource().hlScreenBackground()) {
        CompositionLocalProvider(LocalHLGlassState provides null, LocalHlContainerGap provides HLContainerGap(before = spacing, after = 0.dp)) {
            LazyColumn(
                Modifier.imePadding().fillMaxSize().scrollDismissesKeyboard(), state,
                contentPadding = PaddingValues(
                    start = page.calculateStartPadding(direction), top = safeArea.calculateTopPadding() + page.calculateTopPadding(),
                    end = page.calculateEndPadding(direction), bottom = safeArea.calculateBottomPadding() + page.calculateBottomPadding(),
                ),
                verticalArrangement = Arrangement.spacedBy(spacing),
                horizontalAlignment = Alignment.CenterHorizontally,
                content = content,
            )
        }
    }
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
    if (header != null) item(key = headerKey) { HLLazyBlock { header() } }
    itemsIndexed(items, key = { _, item -> key(item) }) { index, item ->
        val top = if (index == 0) HLFormRowMetrics.sectionRadius else 0.dp
        val bottom = if (index == items.lastIndex) HLFormRowMetrics.sectionRadius else 0.dp
        Box(
            Modifier
                .widthIn(max = HLLayout.readableWidth)
                .fillMaxWidth()
                .background(HLSurface.secondary, RoundedCornerShape(topStart = top, topEnd = top, bottomStart = bottom, bottomEnd = bottom))
                .heightIn(min = HLLayout.rowPitch)
                .padding(HLFormRowMetrics.insets),
            Alignment.CenterStart,
        ) { row(item) }
    }
}

/** What stands in a lazy list without a row's surface, as wide as the cards. */
@Composable
fun HLLazyBlock(modifier: Modifier = Modifier, content: @Composable () -> Unit) = Box(modifier.widthIn(max = HLLayout.readableWidth).fillMaxWidth()) { content() }
