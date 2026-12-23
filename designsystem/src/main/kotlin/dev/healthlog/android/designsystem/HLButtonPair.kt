package dev.healthlog.android.designsystem

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.IntrinsicMeasurable
import androidx.compose.ui.layout.IntrinsicMeasureScope
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.Measurable
import androidx.compose.ui.layout.MeasurePolicy
import androidx.compose.ui.layout.MeasureResult
import androidx.compose.ui.layout.MeasureScope
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp

/** The order of a stacked [HLButtonPair]. */
enum class HLButtonPairOrder {
    /** The main action on top, as in a stacked alert. */
    primaryFirst,

    /** The order of the row, leading button on top: for two equal actions. */
    reading,
    ;

    enum class Slot { primary, secondary }

    /** From top to bottom. Side by side the secondary one always leads. */
    val stacked: List<Slot>
        get() = if (this == primaryFirst) listOf(Slot.primary, Slot.secondary) else listOf(Slot.secondary, Slot.primary)
}

object HLButtonPair {
    // omitted: Order: Kotlin has no nested alias; the type is HLButtonPairOrder
    /** Room between the two buttons, in both arrangements. */
    val gap: Dp get() = HLLayout.buttonGap
}

/**
 * Two buttons that belong together. Side by side both are equally wide, the
 * main action at the trailing edge. They stand one above the other from the
 * first accessibility text size on, and below that as soon as one of them no
 * longer has room for its whole label on one line at full size.
 */
@Composable
fun HLButtonPair(
    primary: @Composable () -> Unit,
    secondary: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    order: HLButtonPairOrder = HLButtonPairOrder.primaryFirst,
) {
    val stacked = @Composable {
        Column(verticalArrangement = Arrangement.spacedBy(HLButtonPair.gap), horizontalAlignment = Alignment.CenterHorizontally) {
            for (slot in order.stacked) {
                when (slot) {
                    HLButtonPairOrder.Slot.primary -> primary()
                    HLButtonPairOrder.Slot.secondary -> secondary()
                }
            }
        }
    }
    val sideBySide = @Composable {
        HLEqualWidthRow(HLButtonPair.gap) {
            secondary()
            primary()
        }
    }
    ViewThatFits(modifier, if (LocalDynamicTypeSize.current.isAccessibilitySize) listOf(stacked) else listOf(sideBySide, stacked))
}

/**
 * A row whose elements share the width evenly. Asked for the width it would
 * like, it answers with what the widest element needs for each of them, which
 * is how [ViewThatFits] sees that a pair does not fit.
 */
@Composable
internal fun HLEqualWidthRow(spacing: Dp, modifier: Modifier = Modifier, content: @Composable () -> Unit) =
    Layout(content, modifier, HLEqualWidthPolicy(spacing))

private data class HLEqualWidthPolicy(private val spacing: Dp) : MeasurePolicy {
    override fun MeasureScope.measure(measurables: List<Measurable>, constraints: Constraints): MeasureResult {
        if (measurables.isEmpty()) return layout(0, 0) {}
        val gap = spacing.roundToPx()
        val gaps = gap * (measurables.size - 1)
        val width = if (constraints.hasBoundedWidth) constraints.maxWidth else maxIntrinsicWidth(measurables, constraints.maxHeight)
        val each = ((width - gaps) / measurables.size).coerceAtLeast(0)
        val height = measurables.maxOf { it.minIntrinsicHeight(each) }.coerceAtMost(constraints.maxHeight)
        val share = Constraints(minWidth = each, maxWidth = each, minHeight = height, maxHeight = maxOf(height, constraints.maxHeight))
        val children = measurables.map { it.measure(share) }
        val tallest = children.maxOf { it.height }
        return layout(width, tallest) {
            children.forEachIndexed { index, child -> child.placeRelative(index * (each + gap), (tallest - child.height) / 2) }
        }
    }

    override fun IntrinsicMeasureScope.maxIntrinsicWidth(measurables: List<IntrinsicMeasurable>, height: Int): Int {
        if (measurables.isEmpty()) return 0
        return measurables.maxOf { it.maxIntrinsicWidth(height) } * measurables.size + spacing.roundToPx() * (measurables.size - 1)
    }

    override fun IntrinsicMeasureScope.minIntrinsicWidth(measurables: List<IntrinsicMeasurable>, height: Int): Int = maxIntrinsicWidth(measurables, height)

    override fun IntrinsicMeasureScope.minIntrinsicHeight(measurables: List<IntrinsicMeasurable>, width: Int): Int {
        if (measurables.isEmpty()) return 0
        val each = (width - spacing.roundToPx() * (measurables.size - 1)) / measurables.size
        return measurables.maxOf { it.minIntrinsicHeight(each.coerceAtLeast(0)) }
    }

    override fun IntrinsicMeasureScope.maxIntrinsicHeight(measurables: List<IntrinsicMeasurable>, width: Int): Int = minIntrinsicHeight(measurables, width)
}
