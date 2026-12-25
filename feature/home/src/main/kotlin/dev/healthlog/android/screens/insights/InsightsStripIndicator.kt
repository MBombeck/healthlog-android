package dev.healthlog.android.screens.insights

import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.State
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.healthlog.android.designsystem.Font
import dev.healthlog.android.designsystem.HLMenuSign
import dev.healthlog.android.designsystem.HLSpace
import dev.healthlog.android.designsystem.HLSurface
import dev.healthlog.android.designsystem.HLText
import dev.healthlog.android.designsystem.LocalDynamicTypeSize
import dev.healthlog.android.designsystem.Text
import dev.healthlog.android.designsystem.swiftUISnappy
import kotlin.math.abs
import kotlin.math.floor

/** Where the pager stands, in pages, for the capsule. A swipe is followed as it is; a jump across the strip is travelled. */
@Stable
class InsightsStripIndicatorModel(private val place: () -> Float) {
    /** What the capsule still lags behind the pager after a jump. */
    private val lag = Animatable(0f)

    val progress: Float get() = place() + lag.value

    /** Before the pager jumps to [page]: the capsule stays where it is. */
    suspend fun hold(before: Int) {
        val distance = progress - before
        if (abs(distance) >= InsightsStripGeometry.jumpDistance) lag.snapTo(distance)
    }

    suspend fun travel() {
        if (lag.value != 0f) lag.animateTo(0f, swiftUISnappy(0.28))
    }
}

/** Where the capsule stands and how far the strip has to scroll, without a view. */
object InsightsStripGeometry {
    /** From this many pages on a change is a jump, which the capsule travels by itself; below it follows the finger. */
    const val jumpDistance = 1.5f

    /** How much of the next pill stays in view beside the chosen one, in dp. */
    const val peek = 44f

    /** The pill each page belongs to. */
    fun entryIndexByPage(order: List<InsightsTabSelection>, entries: List<InsightsStripEntry>): List<Int> =
        order.map { page -> entries.indexOfFirst { it.hosts(page) }.coerceAtLeast(0) }

    /** Between two pages the capsule stands between their pills. Within a group it rests. */
    fun indicatorFrame(progress: Float, entryIndexByPage: List<Int>, frames: List<Rect?>): Rect? {
        if (entryIndexByPage.isEmpty()) return null
        val clamped = progress.coerceIn(0f, (entryIndexByPage.size - 1).toFloat())
        val lower = floor(clamped).toInt()
        val from = frames.getOrNull(entryIndexByPage[lower]) ?: return null
        val to = frames.getOrNull(entryIndexByPage[minOf(lower + 1, entryIndexByPage.size - 1)]) ?: return from
        val fraction = clamped - lower
        fun between(a: Float, b: Float) = a + (b - a) * fraction
        return Rect(between(from.left, to.left), between(from.top, to.top), between(from.right, to.right), between(from.bottom, to.bottom))
    }

    /** Just far enough that the pill stands in view with a bit of its neighbour. Null: it does already, or the strip does not scroll. */
    fun offsetToShow(pillMinX: Float, pillMaxX: Float, offset: Float, viewport: Float, content: Float, peek: Float): Float? {
        if (viewport <= 0 || content <= viewport + 0.5f) return null
        val wantedMin = pillMinX - peek
        val wantedMax = pillMaxX + peek
        val target = when {
            // Wider than the room: its middle in the middle.
            wantedMax - wantedMin >= viewport -> (pillMinX + pillMaxX - viewport) / 2
            wantedMin < offset -> wantedMin
            wantedMax > offset + viewport -> wantedMax - viewport
            else -> offset
        }.coerceIn(0f, content - viewport)
        return target.takeUnless { abs(it - offset) < 0.5f }
    }
}

/** The words of a pill, and the menu sign of a group. */
@Composable
internal fun InsightsPillLabel(title: String, showsChevron: Boolean, stripWidth: Dp, color: Color) = Row(
    horizontalArrangement = Arrangement.spacedBy(HLSpace.xs), verticalAlignment = Alignment.CenterVertically,
) {
    val cap = InsightsMetricTabStrip.pillTitleMaxWidth(stripWidth, trailing = if (showsChevron) HLSpace.xl else 0.dp)
    Text(
        title,
        if (cap == null) Modifier else Modifier.widthIn(max = cap),
        font = Font.hlSubhead.weight(Font.Weight.semibold),
        foregroundStyle = color,
        lineLimit = 1,
        minimumScaleFactor = InsightsMetricTabStrip.pillTitleScale(LocalDynamicTypeSize.current.isAccessibilitySize),
    )
    if (showsChevron) HLMenuSign(ink = color)
}

/**
 * The one filled capsule of the strip, over the pills and under no finger. It
 * stands on the pill of the page and travels with the pager; what it covers is
 * drawn again in the colour of the page.
 */
@Composable
internal fun InsightsStripIndicator(model: InsightsStripIndicatorModel, entryIndexByPage: List<Int>, frames: State<List<Rect?>>, modifier: Modifier = Modifier, labels: @Composable () -> Unit) {
    val ink = HLText.primary
    val outline = remember { Path() }
    Box(
        modifier.fillMaxSize().clearAndSetSemantics {}.drawWithContent {
            val frame = InsightsStripGeometry.indicatorFrame(model.progress, entryIndexByPage, frames.value) ?: return@drawWithContent
            outline.rewind()
            outline.addRoundRect(RoundRect(frame, CornerRadius(frame.height / 2)))
            drawPath(outline, ink)
            clipPath(outline) { this@drawWithContent.drawContent() }
        },
    ) {
        Layout(labels) { parts, constraints ->
            val placed = parts.map { it.measure(Constraints()) }
            layout(constraints.maxWidth, constraints.maxHeight) {
                placed.forEachIndexed { index, label ->
                    val frame = frames.value.getOrNull(index) ?: return@forEachIndexed
                    val at = Offset(frame.center.x - label.width / 2f, frame.center.y - label.height / 2f)
                    label.place(at.x.toInt(), at.y.toInt())
                }
            }
        }
    }
}

// inlined: report, isJump, jumps, tolerance: the pager gives its place itself; InsightsStripIndicatorModel.hold and travel
// inlined: InsightsStripScrollState, InsightsPillFrameKey: the strip measures its pills, see InsightsMetricTabStrip
// inlined: invertedLabels, Label: the labels the strip hands over
// inlined: selectedPage: position of the indicator model
