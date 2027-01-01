package dev.healthlog.android.designsystem

import androidx.compose.animation.core.AnimationSpec
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.runtime.key
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.tappableElement
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow

/**
 * `Tab(_:systemImage:value:)`. [accessibilityLabel] is read instead of the title.
 * [isAction] is a button among the tabs: a filled disc without a word under it, as in the web app.
 */
data class Tab<Value>(val title: String, val systemImage: String, val value: Value, val accessibilityLabel: String = title, val isAction: Boolean = false)

/**
 * The measures of the tab bar the system draws on iOS, read off docs/screenshots
 * of the iOS repository. Those pictures show a phone of 440 points on 1206
 * pixels: a point is 2.741 pixels there, see PORTING.md.
 */
object TabBarMetrics {
    val height: Dp = 62.dp

    /** From the bar to the sides and the lower edge of the screen. */
    val margin: Dp = 21.dp

    /** From the edge of the bar to the capsule under the chosen tab. */
    val inset: Dp = 4.4.dp

    /** How much of its width a capsule shares with the next one. */
    val overlap: Dp = 7.9.dp

    internal val iconTop: Dp = 6.6.dp
    internal val iconWidth: Dp = 30.6.dp
    internal val iconHeight: Dp = 26.3.dp
    internal val iconSize: Dp = 23.dp
    internal val titleTop: Dp = 33.9.dp
    internal val titleSize: Dp = 10.dp

    /** Below this a word is cut rather than shrunk. */
    internal val smallestTitle: Dp = 7.5.dp

    /** What a finger needs, less what a capsule shares with the next one. */
    internal val smallestCell: Dp = 48.dp - overlap

    /** What stays free between two words. */
    internal val titleGap: Dp = 4.dp

    /** The plus of the web app: `h-14 w-14`, and the arms of its sign. There it stands on the edge of the bar, here inside it, clear of what floats above. */
    val actionDiameter: Dp = 56.dp
    internal val actionIconSize: Dp = 20.dp

    /** What a page leaves free above the lower edge of the screen. */
    val safeArea: Dp = height + margin

    /** The bar of a phone; it does not grow over a wide window. */
    val maxWidth: Dp = 440.dp
}

/** `TabView` as the phone shows it: the pages, and floating over them one bar of glass. */
@Composable
fun <Value> TabView(tabs: List<Tab<Value>>, selection: Value, onSelect: (Value) -> Unit, modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    // The three buttons of older Android versions keep their own strip; the handle of the gesture lies under the bar, as on iOS.
    val buttons = WindowInsets.tappableElement.asPaddingValues().calculateBottomPadding()
    HLGlassScope {
        Box(modifier.fillMaxSize()) {
            Box(Modifier.fillMaxSize().hlGlassSource()) {
                CompositionLocalProvider(
                    // Glass on a page has the page behind it, not the bar's view of it.
                    LocalHLGlassState provides null,
                    LocalSafeAreaInsets provides PaddingValues(bottom = TabBarMetrics.safeArea + buttons),
                    content = content,
                )
            }
            TabBar(tabs, selection, onSelect, Modifier.align(Alignment.BottomCenter).padding(start = TabBarMetrics.margin, end = TabBarMetrics.margin, bottom = TabBarMetrics.margin + buttons))
        }
    }
}

/**
 * Where the tabs of a bar stand. They are as wide as each other, as on iOS, while
 * the words keep clear of one another. Where they do not, a long word takes room
 * from the short one on its side of the action, which keeps its place in the
 * middle. Is that not enough either, all words shrink by the same [scale].
 */
internal data class TabBarCells(val widths: List<Dp>, val scale: Float) {
    fun start(index: Int): Dp = widths.take(index).fold(0.dp, Dp::plus)

    companion object {
        /** @param words how wide each word stands at its full size, null for the action */
        fun of(words: List<Dp?>, width: Dp, smallest: Float): TabBarCells {
            val even = width / words.size
            val clear = words.map { it ?: TabBarMetrics.actionDiameter }
            if (clear.all { it + TabBarMetrics.titleGap / 2 <= even } && clear.zipWithNext().all { (one, next) -> (one + next) / 2 + TabBarMetrics.titleGap <= even }) return TabBarCells(words.map { even }, 1f)
            val action = words.indexOf(null)
            val sides = if (action < 0) listOf(words.filterNotNull()) else listOf(words.take(action).filterNotNull(), words.drop(action + 1).filterNotNull())
            val each = (width - if (action < 0) 0.dp else TabBarMetrics.actionDiameter) / sides.sumOf { it.size }
            val scale = sides.minOf { fitting(it, each * it.size) }.coerceAtLeast(smallest)
            val cells = sides.map { side -> shared(side.map { maxOf(it * scale + TabBarMetrics.titleGap, TabBarMetrics.smallestCell) }, each * side.size) }
            return TabBarCells(if (action < 0) cells.single() else cells[0] + TabBarMetrics.actionDiameter + cells[1], scale)
        }

        /** How large the words of one side can be in [room], 1 at most. */
        private fun fitting(words: List<Dp>, room: Dp): Float {
            var scale = 1f
            // Each pass finds the words that no longer fill the smallest cell.
            repeat(words.size) {
                val (long, short) = words.partition { it * scale + TabBarMetrics.titleGap > TabBarMetrics.smallestCell }
                if (long.isEmpty()) return scale
                scale = minOf(1f, (room - TabBarMetrics.smallestCell * short.size - TabBarMetrics.titleGap * long.size) / long.fold(0.dp, Dp::plus))
            }
            return scale
        }

        /** Every cell gets the same of [room], but none less than it needs as long as there is enough. */
        private fun shared(needs: List<Dp>, room: Dp): List<Dp> {
            var left = room
            var others = needs.size
            val fixed = arrayOfNulls<Dp>(needs.size)
            for (index in needs.indices.sortedByDescending { needs[it] }) {
                fixed[index] = needs[index].coerceIn(left / others, left)
                left -= fixed[index]!!
                others -= 1
            }
            return fixed.map { it!! }
        }
    }
}

@Composable
private fun <Value> TabBar(tabs: List<Tab<Value>>, selection: Value, onSelect: (Value) -> Unit, modifier: Modifier) {
    val dark = HLAppearance.colorScheme == ColorScheme.dark
    BoxWithConstraints(
        modifier
            .widthIn(max = TabBarMetrics.maxWidth - TabBarMetrics.margin * 2)
            .fillMaxWidth()
            .height(TabBarMetrics.height)
            .hlGlassEffect(fallback = HLSurface.secondary)
            // What stands under the glass, so a text below the bar no longer reads.
            .background(hlGlassSolid.opacity(HLFloatingPeriodControl.backingOpacity), Capsule)
            .padding(TabBarMetrics.inset),
    ) {
        val size = LocalDynamicTypeSize.current.inBar(TabBarMetrics.titleSize)
        val wordWidth = rememberTextWidth(Font.system(size, Font.Weight.medium))
        val cells = TabBarCells.of(tabs.map { if (it.isAction) null else wordWidth(it.title) }, maxWidth - TabBarMetrics.overlap, smallest = TabBarMetrics.smallestTitle / size)
        val index = tabs.indexOfFirst { it.value == selection }
        if (index >= 0) {
            val motion: AnimationSpec<Dp> = HLGlassPeriodSegments.lensAnimation(LocalAccessibilityReduceMotion.current)
            val lens by animateDpAsState(cells.start(index), motion, label = "tab lens")
            val lensWidth by animateDpAsState(cells.widths[index] + TabBarMetrics.overlap, motion, label = "tab lens width")
            Box(
                Modifier
                    .offset { IntOffset(lens.roundToPx(), 0) }
                    .width(lensWidth)
                    .fillMaxHeight()
                    .background(Color.Black.opacity(if (dark) 0.42 else 0.085), Capsule),
            )
        }
        Box(Modifier.fillMaxSize().selectableGroup()) {
            tabs.forEachIndexed { position, tab ->
                val start = cells.start(position)
                val capsule = cells.widths[position] + TabBarMetrics.overlap
                if (tab.isAction) {
                    Box(Modifier.offset(x = start).width(capsule).fillMaxHeight(), Alignment.Center) { ActionButton(tab) { onSelect(tab.value) } }
                    return@forEachIndexed
                }
                val isSelected = position == index
                val ink = if (isSelected) HLText.primary else SystemColor.label
                Box(
                    Modifier
                        .offset(x = start)
                        .width(capsule)
                        .fillMaxHeight()
                        .testTag(tab.systemImage)
                        .selectable(
                            selected = isSelected,
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                            role = Role.Tab,
                            onClick = { onSelect(tab.value) },
                        )
                        .semantics { contentDescription = tab.accessibilityLabel },
                    contentAlignment = Alignment.TopCenter,
                ) {
                    Box(Modifier.offset(y = TabBarMetrics.iconTop).size(TabBarMetrics.iconWidth, TabBarMetrics.iconHeight), Alignment.Center) {
                        Image(tab.systemImage, font = Font.system(TabBarMetrics.iconSize, Font.Weight.medium), foregroundStyle = ink, filled = true)
                    }
                    Text(
                        tab.title, Modifier.offset(y = TabBarMetrics.titleTop).widthIn(max = cells.widths[position] - TabBarMetrics.titleGap / 2).clearAndSetSemantics {},
                        Font.system(size * cells.scale, Font.Weight.medium), ink,
                        // The cells have room for it. A font that does not shrink evenly is a point off.
                        lineLimit = 1, minimumScaleFactor = 0.9f,
                    )
                }
            }
        }
    }
}

/** The ink and the page colour of the web app, which are those of this app. Like the other signs of the bar it does not grow with the text size. */
@Composable
private fun <Value> ActionButton(tab: Tab<Value>, action: () -> Unit) = Button(
    action,
    // Higher than the room inside the inset of the bar.
    Modifier.requiredSize(TabBarMetrics.actionDiameter).testTag(tab.systemImage).semantics { contentDescription = tab.accessibilityLabel },
    style = hlPressable(),
) {
    val ink = if (HLAppearance.colorScheme == ColorScheme.dark) HLSurface.primary else HLSurface.secondary
    Box(Modifier.size(TabBarMetrics.actionDiameter).background(HLText.primary, Circle), Alignment.Center) {
        Image("plus", font = Font.system(TabBarMetrics.actionIconSize, Font.Weight.semibold), foregroundStyle = ink)
    }
}

/** Asks the page in front to go back to its top: iOS does so on a tap on the tab that is already chosen. */
val LocalScrollsToTop = compositionLocalOf<Flow<Unit>> { emptyFlow() }

/** Counts how often the page around was left. A page starts at its top again when it is shown anew. */
val LocalPageVisit = compositionLocalOf { 0 }

/** The place a page has scrolled to, forgotten once the page was left ([LocalPageVisit]). */
@Composable
fun rememberPageScrollState(): ScrollState = key(LocalPageVisit.current) { rememberScrollState() }

/** For a page that scrolls. [HLPage] and [HLForm] have it. */
@Composable
internal fun ScrollsToTop(state: ScrollState) {
    val requests = LocalScrollsToTop.current
    LaunchedEffect(requests, state) { requests.collect { state.animateScrollTo(0) } }
}

// omitted: the bar's own drag from tab to tab: the system does it on iOS, a tap is enough here
