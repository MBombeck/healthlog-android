package dev.healthlog.android.designsystem

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.layout
import androidx.compose.ui.semantics.isTraversalGroup
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.traversalIndex
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** What the container around an element already puts above and below it. A section header adds or takes back only the difference. */
data class HLContainerGap(val before: Dp, val after: Dp) {
    companion object {
        /** A container that says nothing: a foreign stack, a plain list. */
        val none = HLContainerGap(before = 0.dp, after = 0.dp)
    }
}

/** `hlContainerGap` in the environment. */
val LocalHlContainerGap = compositionLocalOf { HLContainerGap.none }

/** `.hlContainerGap(_:)`: states the gap a hand-built stack puts between its elements. */
@Composable
fun HlContainerGap(spacing: Dp, content: @Composable () -> Unit) =
    CompositionLocalProvider(LocalHlContainerGap provides HLContainerGap(before = spacing, after = spacing), content = content)

/** How a page lays out its blocks. */
enum class HLPageColumns {
    /** One column, as on the phone. */
    single,

    /** Two blocks side by side once the page reaches [HLLayout.sideBySideMinimum], one under the other below it. */
    sideBySide,
    ;

    enum class Arrangement { stacked, sideBySide }

    fun arrangement(width: Dp): Arrangement =
        if (this == sideBySide && width >= HLLayout.sideBySideMinimum) Arrangement.sideBySide else Arrangement.stacked

    /** Side by side the leading column is read first; a single column keeps the order on screen. */
    fun readingPriority(leading: Boolean): Float = if (this == sideBySide && leading) 1f else 0f

    companion object {
        /** Half of [width] less half the card gap between the two. */
        fun columnWidth(width: Dp): Dp = ((width - HLLayout.cardGap) / 2).coerceAtLeast(0.dp)
    }
}

/** The side margin at a measured width: the page margin, or as much as centres the content at [HLLayout.readableWidth]. */
object HLPageMargins {
    fun side(width: Dp?): Dp = if (width == null) HLLayout.pageMargin else maxOf(HLLayout.pageMargin, (width - HLLayout.readableWidth) / 2)

    fun contentWidth(width: Dp): Dp = (width - side(width) * 2).coerceAtLeast(0.dp)

    // omitted: listInsets: a list here never reaches under a side bar, its margins are side(width)
    // omitted: hiddenEdge: see listInsets
}

object HLPage {
    /** Insets between the page's edge and its content. */
    val insets: PaddingValues get() = HLLayout.pageInsets

    /** Vertical gap between two elements of the page. */
    val spacing: Dp get() = HLLayout.cardGap

    fun maximumContentWidth(readable: Boolean): Dp? = if (readable) HLLayout.readableWidth else null
}

/**
 * The room bars take over a page: the status bar or a bar at the top, the tab
 * bar or a floating control at the bottom. iOS hands it down as the safe area;
 * whoever draws the bar provides it here. The keyboard is not in it: a view that
 * scrolls stands above the keyboard (`imePadding()` outside its `verticalScroll`,
 * which [HLPage] and [HLNavigationPage] bring along), or the field someone types
 * into can lie behind it.
 */
val LocalSafeAreaInsets = compositionLocalOf { PaddingValues(0.dp) }

/**
 * The frame of every scrolling page: one margin, one gap between cards, the app
 * background. The content grows to the readable width and stands centred
 * beyond it. The stack is not lazy: all cards of a page exist.
 */
@Composable
fun HLPage(modifier: Modifier = Modifier, readable: Boolean = true, scrollState: ScrollState = rememberScrollState(), content: @Composable ColumnScope.() -> Unit) {
    val safeArea = LocalSafeAreaInsets.current
    ScrollsToTop(scrollState)
    Box(modifier.fillMaxSize().hlGlassSource().hlScreenBackground()) {
        // Glass inside the page has only the page's colour behind it.
        CompositionLocalProvider(LocalHLGlassState provides null) {
            Box(Modifier.imePadding().fillMaxSize().verticalScroll(scrollState).alwaysBounces().padding(safeArea), contentAlignment = Alignment.TopCenter) {
                HlContainerGap(HLPage.spacing) {
                    Column(
                        Modifier
                            .padding(HLPage.insets)
                            .widthIn(max = HLPage.maximumContentWidth(readable) ?: Dp.Unspecified)
                            .fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(HLPage.spacing),
                        content = content,
                    )
                }
            }
        }
    }
}

/**
 * iOS pulls every page past its edge, also one that fits the screen. Compose
 * only asks the overscroll where something scrolls, so the content is always
 * one pixel longer than the view.
 */
internal fun Modifier.alwaysBounces(): Modifier = layout { measurable, constraints ->
    val content = measurable.measure(constraints.copy(minHeight = constraints.minHeight + 1))
    layout(content.width, content.height) { content.place(0, 0) }
}

/** The two blocks of a two-column page. [secondary] is part of the page, never a second navigation stack. */
@Composable
fun HLPageColumnsContent(
    columns: HLPageColumns,
    modifier: Modifier = Modifier,
    primary: @Composable ColumnScope.() -> Unit,
    secondary: @Composable ColumnScope.() -> Unit,
) {
    val column = @Composable { leading: Boolean, blocks: @Composable ColumnScope.() -> Unit ->
        HlContainerGap(HLLayout.cardGap) {
            Column(
                Modifier.semantics {
                    isTraversalGroup = true
                    traversalIndex = -columns.readingPriority(leading)
                },
                verticalArrangement = Arrangement.spacedBy(HLLayout.cardGap),
                content = blocks,
            )
        }
    }
    HLPageColumnsLayout(columns, modifier.semantics { isTraversalGroup = true }) {
        column(true, primary)
        column(false, secondary)
    }
}

/** Places the two columns from the width it is offered, in the same pass. */
@Composable
internal fun HLPageColumnsLayout(columns: HLPageColumns, modifier: Modifier = Modifier, content: @Composable () -> Unit) = Layout(content, modifier) { blocks, constraints ->
    val width = constraints.maxWidth
    val gap = HLLayout.cardGap.roundToPx()
    when (columns.arrangement(width.toDp())) {
        HLPageColumns.Arrangement.sideBySide -> {
            val each = HLPageColumns.columnWidth(width.toDp()).roundToPx()
            val children = blocks.map { it.measure(Constraints.fixedWidth(each)) }
            layout(width, children.maxOfOrNull { it.height } ?: 0) {
                children.forEachIndexed { index, child -> child.placeRelative(index * (each + gap), 0) }
            }
        }
        HLPageColumns.Arrangement.stacked -> {
            val children = blocks.map { it.measure(Constraints.fixedWidth(width)) }
            // An empty column takes no gap.
            val visible = children.filter { it.height > 0 }
            layout(width, visible.sumOf { it.height } + gap * (visible.size - 1).coerceAtLeast(0)) {
                var y = 0
                for (child in visible) {
                    child.placeRelative(0, y)
                    y += child.height + gap
                }
            }
        }
    }
}

// omitted: hlPageMargins: part of HLForm, which draws the list iOS takes from the system
// inlined: HLLayout.cardGap 5 of 9, HLLayout.pageTop 0 of 1, HLLayout.rowPitch 0 of 1: the list of iOS is HLForm here
