package dev.healthlog.android.designsystem

import androidx.compose.animation.core.AnimationSpec
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.snap
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInParent
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import kotlin.math.max

object HLFloatingPeriodControl {
    /** From the first accessibility size on the control is a menu that names the chosen period in full. */
    fun usesMenu(at: DynamicTypeSize): Boolean = at.isAccessibilitySize

    /** The widest the segmented capsule grows. */
    val maxWidth: Dp = 320.dp

    /** Whether the capsule takes only the width of its content. */
    fun isCompact(at: DynamicTypeSize): Boolean = usesMenu(at)

    /** How much of the card surface stands under the glass: text under the capsule no longer reads, the page's light still shows. */
    internal const val backingOpacity = 0.86
}

/** The one floating glass control of a chart page: the periods as segments on a capsule, the chosen one under a lens that springs over. */
@Composable
fun <Option : HLRangeOption> HLFloatingPeriodControl(
    options: List<Option>,
    selection: Option,
    onSelect: (Option) -> Unit,
    modifier: Modifier = Modifier,
    accessibilityLabelText: String = localizedString("Period"),
) {
    val compact = HLFloatingPeriodControl.isCompact(LocalDynamicTypeSize.current)
    val haptics = LocalHapticFeedback.current
    val interactionSource = remember { MutableInteractionSource() }
    val surface = if (LocalAccessibilityReduceTransparency.current) {
        Modifier.background(HLSurface.secondary, Capsule)
    } else {
        Modifier
            .hlGlassEffect(interactionSource = interactionSource, fallback = HLSurface.secondary)
            .background(HLSurface.secondary.opacity(HLFloatingPeriodControl.backingOpacity), Capsule)
    }
    Box(
        modifier
            .padding(start = HLSpace.lg, end = HLSpace.lg, bottom = HLSpace.sm)
            .then(if (compact) Modifier else Modifier.widthIn(max = HLFloatingPeriodControl.maxWidth))
            // Over the glass, so it stands apart from a card of the same colour behind it.
            .strokeBorder(HLFloatingCapsuleEdge.gradient(), HLFloatingCapsuleEdge.lineWidth, Capsule)
            .then(surface)
            .padding(horizontal = if (compact) HLSpace.md else HLSpace.xs, vertical = if (compact) HLSpace.xs else 0.dp),
        contentAlignment = Alignment.Center,
    ) {
        if (compact) {
            Box(Modifier.heightIn(min = HLHitTarget.minimum), contentAlignment = Alignment.Center) {
                MenuPicker(
                    accessibilityLabelText, options, selection,
                    {
                        if (it != selection) haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
                        onSelect(it)
                    },
                    { it.rangeAccessibilityLabel },
                )
            }
        } else {
            HLGlassPeriodSegments(options, selection, onSelect)
        }
    }
}

/**
 * The rim of the capsule. Not a frame: half a point, lit from above like the
 * edge of glass, a breath of aqua along the sides, and the grey of a separator
 * below, without which light mode would not show it at all.
 */
object HLFloatingCapsuleEdge {
    /** A hairline on every display. */
    val lineWidth: Dp = 0.5.dp

    /** The light along the top. */
    const val highlightOpacity = 0.55

    /** The hint of liquid metal along the sides. */
    const val aquaOpacity = 0.16

    @Composable
    fun gradient(): Brush = Brush.verticalGradient(
        0f to Color.White.opacity(highlightOpacity),
        0.5f to Color(0.55f, 0.85f, 0.9f).opacity(aquaOpacity),
        1f to HLColor.separator,
    )
}

object HLGlassPeriodSegments {
    /** Height of a segment: the tap target, so every period is easy to hit. */
    val segmentHeight: Dp = HLHitTarget.minimum

    /** The glide of the lens; without motion it moves at once. */
    fun <T> lensAnimation(reduceMotion: Boolean): AnimationSpec<T> = if (reduceMotion) snap() else swiftUISpring(response = 0.32, dampingFraction = 0.72)

    /**
     * The segment a touch at [at] stands on, else the nearest: a finger that slides past an end keeps the last one. Null
     * while the place of one of them is not known.
     */
    fun segment(at: Float, `in`: List<Rect?>): Int? {
        val frames = `in`.filterNotNull()
        if (frames.isEmpty() || frames.size != `in`.size) return null
        val hit = frames.indexOfFirst { at >= it.left && at < it.right }
        return if (hit >= 0) hit else frames.indices.minBy { distance(at, frames[it]) }
    }

    private fun distance(x: Float, frame: Rect): Float = if (x < frame.left) frame.left - x else max(0f, x - frame.right)
}

/**
 * The segments of the period control. A label never wraps, it shrinks a little
 * at the larger standard sizes.
 *
 * A finger may slide from one period to another: the lens follows it, each new
 * segment ticks, and the period is chosen when the finger lifts, so the chart
 * reads once and not for every segment on the way. The whole bar takes the
 * touch. TalkBack has one button per period.
 */
@Composable
fun <Option : HLRangeOption> HLGlassPeriodSegments(options: List<Option>, selection: Option, onSelect: (Option) -> Unit, modifier: Modifier = Modifier) {
    val haptics = LocalHapticFeedback.current
    val spoken = localizedString("Select time range")
    // Where each segment stands, in the order of the periods.
    val frames = remember(options) { mutableStateListOf<Rect?>().apply { repeat(options.size) { add(null) } } }
    fun option(at: Float): Option? = HLGlassPeriodSegments.segment(at, frames)?.let { options[it] }

    // The period under the finger. A touch the system takes away leaves nothing behind.
    var touched by remember(options) { mutableStateOf<Option?>(null) }
    val shown = touched ?: selection
    val choose by rememberUpdatedState({ chosen: Option -> if (chosen != selection) onSelect(chosen) })
    OnChange(shown) { _, _ -> haptics.performHapticFeedback(HapticFeedbackType.SegmentTick) }
    BoxWithConstraints(
        modifier
            .fillMaxWidth()
            .testTag("hl.periodBar")
            .pointerInput(options) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    try {
                        var change = down
                        while (change.pressed) {
                            option(change.position.x)?.let { touched = it }
                            change.consume()
                            change = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: return@awaitEachGesture
                            if (change.isConsumed) return@awaitEachGesture
                        }
                        change.consume()
                        option(change.position.x)?.let { choose(it) }
                    } finally {
                        touched = null
                    }
                }
            }
            .selectableGroup()
            .semantics { contentDescription = spoken },
    ) {
        val segment = maxWidth / options.size.coerceAtLeast(1)
        val lens by animateDpAsState(
            segment * options.indexOf(shown).coerceAtLeast(0),
            HLGlassPeriodSegments.lensAnimation(LocalAccessibilityReduceMotion.current),
            label = "lens",
        )
        Box(
            Modifier
                .offset { IntOffset(lens.roundToPx(), 0) }
                .width(segment)
                .height(HLGlassPeriodSegments.segmentHeight)
                .padding(vertical = HLSpace.xs)
                .background(HLText.primary.opacity(0.1), Capsule)
                .strokeBorder(HLText.primary.opacity(0.12), 0.5.dp, Capsule),
        )
        Row {
            for ((index, option) in options.withIndex()) {
                val isSelected = option == shown
                Box(
                    Modifier
                        .width(segment)
                        .height(HLGlassPeriodSegments.segmentHeight)
                        .onPlaced { frames[index] = it.boundsInParent() }
                        .semantics(mergeDescendants = true) {
                            contentDescription = option.rangeAccessibilityLabel
                            role = Role.Tab
                            selected = option == selection
                            onClick {
                                onSelect(option)
                                true
                            }
                        }
                        .padding(horizontal = HLSpace.xs),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        option.label,
                        font = Font.hlSubhead.weight(if (isSelected) Font.Weight.semibold else Font.Weight.medium).monospacedDigit(),
                        foregroundStyle = if (isSelected) HLText.primary else HLText.secondary,
                        lineLimit = 1,
                        minimumScaleFactor = 0.7f,
                        multilineTextAlignment = TextAlign.Center,
                    )
                }
            }
        }
    }
}

/**
 * `.hlPeriodBar(selection:label:isShown:)`: a page with the period control
 * floating over its lower edge. The page ends above the capsule, so scrolled to
 * its end no card stays under it.
 */
@Composable
fun <Option : HLRangeOption> HlPeriodBar(
    options: List<Option>,
    selection: Option,
    onSelect: (Option) -> Unit,
    modifier: Modifier = Modifier,
    label: String = localizedString("Period"),
    isShown: Boolean = true,
    content: @Composable () -> Unit,
) {
    val density = LocalDensity.current
    // On a page of a tab it stands above the bar of the tabs, else above the handle of the system.
    val below = maxOf(WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding(), LocalSafeAreaInsets.current.calculateBottomPadding())
    var barHeight by remember { mutableStateOf(0.dp) }
    HLSharedGlassScope {
        Box(modifier.fillMaxSize(), contentAlignment = Alignment.BottomCenter) {
            SafeArea(bottom = if (isShown) barHeight else null, content = content)
            if (isShown) {
                HLFloatingPeriodControl(
                    options,
                    selection,
                    onSelect,
                    Modifier.onSizeChanged { barHeight = with(density) { it.height.toDp() } - below }.padding(top = HLSpace.sm, bottom = below),
                    label,
                )
            }
        }
    }
}
