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
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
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

/** How wide a page's content grows. */
enum class HLPageWidth {
    /** Text, lists and forms: up to [HLLayout.readableWidth], centred beyond it. */
    readable,

    /** Tiles and pairs of cards: up to [HLLayout.surfaceMaxWidth], centred beyond it. */
    surface,
    ;

    val maximumContentWidth: Dp
        get() = when (this) {
            readable -> HLLayout.readableWidth
            surface -> HLLayout.surfaceMaxWidth
        }

    companion object {
        /** The page width the older `readable:` flag stands for. */
        operator fun invoke(readable: Boolean): HLPageWidth = if (readable) HLPageWidth.readable else surface
    }
}

/** How a page lays out its blocks. */
enum class HLPageColumns {
    /** One column, as on the phone. */
    single,

    /** Two equal columns from two modules ([HLLayout.pairMinimum]) on, one under the other below it. */
    pair,

    /** A main block and a narrower one beside it: equal from two modules on, two thirds and one third from four on. */
    supporting,

    /** The first two-column rule, from [HLLayout.sideBySideMinimum] on, for the pages built on it. */
    sideBySide,
    ;

    /** How the two blocks stand at a measured content width. */
    enum class Arrangement { stacked, sideBySide }

    /** The arrangement at the width the page's content gets. [pair] and [supporting] stack from AX3 on. */
    fun arrangement(width: Dp, dynamicTypeSize: DynamicTypeSize = DynamicTypeSize.large): Arrangement {
        val isBeside = when (this) {
            single -> false
            sideBySide -> width >= HLLayout.sideBySideMinimum
            pair, supporting -> HLLayout.stage(width, dynamicTypeSize) >= HLLayoutStage.pair
        }
        return if (isBeside) Arrangement.sideBySide else Arrangement.stacked
    }

    /** Side by side the leading column is read first; a single column keeps the order on screen. */
    fun readingPriority(leading: Boolean): Float = if (this != single && leading) 1f else 0f

    /** The widths of the leading and the trailing column side by side: halves, for [supporting] from four modules on two thirds and one third. */
    fun columnWidths(width: Dp, dynamicTypeSize: DynamicTypeSize = DynamicTypeSize.large): Pair<Dp, Dp> {
        if (this != supporting || HLLayout.stage(width, dynamicTypeSize) < HLLayoutStage.quad) return columnWidth(width) to columnWidth(width)
        val narrow = ((width - HLLayout.cardGap) / 3).coerceIn(0.dp, supportingMaximumWidth)
        return (width - HLLayout.cardGap - narrow).coerceAtLeast(0.dp) to narrow
    }

    companion object {
        /** The widest the narrow column of [supporting] grows. */
        val supportingMaximumWidth: Dp = 400.dp

        /** Half of [width] less half the card gap between the two. */
        fun columnWidth(width: Dp): Dp = ((width - HLLayout.cardGap) / 2).coerceAtLeast(0.dp)
    }
}

/** The side margin at a measured width: the page margin, or as much as centres the content at [HLLayout.readableWidth]. */
object HLPageMargins {
    fun side(width: Dp?): Dp = if (width == null) HLLayout.pageMargin else maxOf(HLLayout.pageMargin, (width - HLLayout.readableWidth) / 2)

    fun contentWidth(width: Dp): Dp = (width - side(width) * 2).coerceAtLeast(0.dp)

    // omitted: listInsets: a list here never reaches under a side bar, its margins are side(width)
    // omitted: hiddenEdge, hidesBothEdges: see listInsets
}

object HLPage {
    /** Insets between the page's edge and its content. */
    val insets: PaddingValues get() = HLLayout.pageInsets

    /** Vertical gap between two elements of the page. */
    val spacing: Dp get() = HLLayout.cardGap

    /** The widest the content grows. */
    fun maximumContentWidth(readable: Boolean): Dp = HLPageWidth(readable).maximumContentWidth

    /** The width the content of a page [containerWidth] wide gets: less the page margins, at most the page width's maximum. */
    fun contentWidth(containerWidth: Dp, width: HLPageWidth): Dp =
        (containerWidth - HLLayout.pageMargin * 2).coerceIn(0.dp, width.maximumContentWidth)

    /** The room on each side between the page's edge and its content: the page margin, more where the content stands centred. */
    fun sideInset(containerWidth: Dp, width: HLPageWidth): Dp =
        maxOf(HLLayout.pageMargin, (containerWidth - contentWidth(containerWidth, width)) / 2)
}

/** The width the content of the surrounding [HLPage] gets, null outside a page and before the page measured itself (`hlPageContentWidth`). */
val LocalHlPageContentWidth = compositionLocalOf<() -> Dp?> { { null } }

/**
 * What the content width of the page decides. A sheet grows wider while it
 * rises: only who gets another answer is composed again, not the page in every frame.
 */
@Composable
fun <Answer> pageWidthAnswer(vararg keys: Any?, decide: (Dp?) -> Answer): Answer {
    val width = LocalHlPageContentWidth.current
    return remember(width, *keys) { derivedStateOf { decide(width()) } }.value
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
 * beyond it; a page of tiles takes [HLPageWidth.surface]. The page says how
 * wide its content is ([LocalHlPageContentWidth]), so an element inside can
 * follow it. The stack is not lazy: all cards of a page exist.
 */
@Composable
fun HLPage(modifier: Modifier = Modifier, width: HLPageWidth = HLPageWidth.readable, scrollState: ScrollState = rememberPageScrollState(), content: @Composable ColumnScope.() -> Unit) {
    val safeArea = LocalSafeAreaInsets.current
    val density = LocalDensity.current
    // The content width worked out from it never changes it.
    var containerWidth by remember { mutableStateOf<Dp?>(null) }
    val contentWidth = remember(width) { { containerWidth?.let { HLPage.contentWidth(it, width) } } }
    ScrollsToTop(scrollState)
    LocalHLPushedPageHead.current?.Follows(scrollState)
    Box(modifier.fillMaxSize().onSizeChanged { containerWidth = with(density) { it.width.toDp() } }.hlGlassSource().hlScreenBackground()) {
        // Glass inside the page has only the page's colour behind it.
        CompositionLocalProvider(
            LocalHLGlassState provides null,
            LocalHlPageContentWidth provides contentWidth,
        ) {
            Box(Modifier.imePadding().fillMaxSize().verticalScroll(scrollState).alwaysBounces().padding(safeArea), contentAlignment = Alignment.TopCenter) {
                HlContainerGap(HLPage.spacing) {
                    Column(
                        Modifier
                            .padding(HLPage.insets)
                            .widthIn(max = width.maximumContentWidth)
                            .fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(HLPage.spacing),
                        content = content,
                    )
                }
            }
        }
    }
}

/** The older spelling: `readable = false` is [HLPageWidth.surface]. */
@Composable
fun HLPage(readable: Boolean, modifier: Modifier = Modifier, scrollState: ScrollState = rememberPageScrollState(), content: @Composable ColumnScope.() -> Unit) =
    HLPage(modifier, HLPageWidth(readable), scrollState, content)

/**
 * A page of two blocks. With [HLPageColumns.pair] they stand next to each other
 * from two modules on, [primary] leading; below that, and on every phone held
 * upright, [primary] stands above [secondary].
 */
@Composable
fun HLPage(
    columns: HLPageColumns,
    modifier: Modifier = Modifier,
    width: HLPageWidth = HLPageWidth.readable,
    scrollState: ScrollState = rememberPageScrollState(),
    primary: @Composable ColumnScope.() -> Unit,
    secondary: @Composable ColumnScope.() -> Unit,
) = HLPage(modifier, width, scrollState) { HLPageColumnsContent(columns, primary = primary, secondary = secondary) }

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
    HLPageColumnsLayout(columns, LocalDynamicTypeSize.current, modifier.semantics { isTraversalGroup = true }) {
        column(true, primary)
        column(false, secondary)
    }
}

/** Places the two columns from the width it is offered, in the same pass. */
@Composable
internal fun HLPageColumnsLayout(
    columns: HLPageColumns,
    dynamicTypeSize: DynamicTypeSize = DynamicTypeSize.large,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) = Layout(content, modifier) { blocks, constraints ->
    val width = constraints.maxWidth
    val gap = HLLayout.cardGap.roundToPx()
    when (columns.arrangement(width.toDp(), dynamicTypeSize)) {
        HLPageColumns.Arrangement.sideBySide -> {
            val (leading, trailing) = columns.columnWidths(width.toDp(), dynamicTypeSize)
            val children = blocks.mapIndexed { index, block -> block.measure(Constraints.fixedWidth((if (index == 0) leading else trailing).roundToPx())) }
            layout(width, children.maxOfOrNull { it.height } ?: 0) {
                children.forEachIndexed { index, child -> child.placeRelative(if (index == 0) 0 else leading.roundToPx() + gap, 0) }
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

// omitted: endsEven, hlFillsColumn, filledHeight, trailingGrowthLimit: two columns that end at one foot, on a wide iPad page; here each column is as high as what is in it
// omitted: hlAlignedToPage, HLAlignedToPageModifier: no screen of iOS 1.8.0 uses it
// omitted: HLPageColumnHeading, hlColumnHeading: the page beside its list, see HLSubpageTitle in port/map.tsv
// omitted: visibleCount: visible, above
// omitted: hlPageMargins: part of HLForm, which draws the list iOS takes from the system
// inlined: HLLayout.cardGap 7 of 11, HLLayout.pageInsets 1 of 3, HLLayout.pageTop 0 of 1, HLLayout.rowPitch 0 of 1: the list of iOS is HLForm here
