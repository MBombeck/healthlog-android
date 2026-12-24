package dev.healthlog.android.designsystem

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.FirstBaseline
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import kotlin.math.max
import kotlin.math.roundToInt

object HLFactRow {
    val labelRole: HLTextRole = HLTextRole.rowTitle
    val valueRole: HLTextRole = HLTextRole.rowValue

    /** The quieter line under the value. */
    val detailRole: HLTextRole = HLTextRole.rowSubtitle
}

/**
 * A label and its value on one line: "Last intake … today, 08:05". Both in the
 * content ink, the value one weight heavier. The label always keeps the width
 * of its words: a value that does not fit beside it wraps at the trailing edge,
 * and one too long for that moves under its label. At the accessibility sizes
 * it always stands there. Several rows stand in an [HLFactGroup]. [valueTint]
 * is the `.foregroundStyle` a caller gives the value, [detail] a quieter line
 * under it.
 */
@Composable
fun HLFactRow(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
    detail: String? = null,
    valueTint: Color = HLFactRow.valueRole.color,
) {
    val stacksAlways = LocalDynamicTypeSize.current.isAccessibilitySize
    // A value under its label reads from the leading edge, beside it from the trailing one.
    var valueStandsUnder by remember { mutableStateOf(false) }
    val leads = stacksAlways || valueStandsUnder
    val alignment = if (leads) TextAlign.Start else TextAlign.End
    HLFactRowLayout(stacksAlways, { valueStandsUnder = it }, modifier.fillMaxWidth().semantics(mergeDescendants = true) {}) {
        Text(label, HLFactRow.labelRole)
        Column(horizontalAlignment = if (leads) Alignment.Start else Alignment.End) {
            Text(value, HLFactRow.valueRole, status = valueTint, multilineTextAlignment = alignment)
            if (detail != null) Text(detail, HLFactRow.detailRole, multilineTextAlignment = alignment)
        }
    }
}

/** Where the label and the value of a fact row stand. In points, like the constants. */
object HLFactRowLayout {
    enum class Arrangement {
        /** Both on one line. */
        beside,

        /** The label on one line, the value wrapped at the trailing edge. */
        besideWrapped,

        /** The value under the label. */
        stacked,
    }

    /** The least gap side by side. */
    val gap: Dp get() = HLSpace.md

    /** The gap one above the other. */
    val stackedSpacing: Dp get() = HLSpace.xxs

    /** The share of the row a value beside its label needs at least. */
    const val minValueShare = 0.4f

    /** The most lines a value wraps to beside its label. */
    const val maxLinesBeside = 2f

    /** [labelWidth] and [valueWidth] on one line each; [valueLinesBeside] the lines the value takes in the room it is given. */
    fun arrangement(available: Float, labelWidth: Float, valueWidth: Float, valueLinesBeside: (Float) -> Float): Arrangement {
        val room = available - labelWidth - gap.value
        if (valueWidth <= room + 0.5f) return Arrangement.beside
        if (room < available * minValueShare) return Arrangement.stacked
        return if (valueLinesBeside(room) <= maxLinesBeside + 0.5f) Arrangement.besideWrapped else Arrangement.stacked
    }
}

// omitted: space, sizeThatFits, placeSubviews, Plan, plan, size: the measuring below; Compose measures and places in one pass
// inlined: HLFactRowLayout: the composable below and the rule above
@Composable
private fun HLFactRowLayout(stacksAlways: Boolean, onStands: (under: Boolean) -> Unit, modifier: Modifier, content: @Composable () -> Unit) =
    Layout(content, modifier) { (label, value), constraints ->
        val gap = HLFactRowLayout.gap.roundToPx()
        val labelLine = label.maxIntrinsicWidth(Constraints.Infinity)
        val valueLine = value.maxIntrinsicWidth(Constraints.Infinity)
        val available = if (constraints.hasBoundedWidth) constraints.maxWidth else labelLine + gap + valueLine
        val arrangement = if (stacksAlways) {
            HLFactRowLayout.Arrangement.stacked
        } else {
            HLFactRowLayout.arrangement(available / density, labelLine / density, valueLine / density) { room ->
                val line = value.minIntrinsicHeight(Constraints.Infinity)
                if (line == 0) 1f else value.minIntrinsicHeight((room * density).roundToInt()).toFloat() / line
            }
        }
        val stands = arrangement == HLFactRowLayout.Arrangement.stacked
        onStands(stands)
        if (stands) {
            val across = Constraints(maxWidth = available)
            val first = label.measure(across)
            val second = value.measure(across)
            val top = first.height + HLFactRowLayout.stackedSpacing.roundToPx()
            layout(available, top + second.height, mapOf(FirstBaseline to first[FirstBaseline])) {
                first.placeRelative(0, 0)
                second.placeRelative(0, top)
            }
        } else {
            val first = label.measure(Constraints(maxWidth = labelLine))
            val second = value.measure(Constraints(maxWidth = max(available - labelLine - gap, if (arrangement == HLFactRowLayout.Arrangement.beside) valueLine else 0)))
            // Both first lines on one baseline.
            val baseline = max(first[FirstBaseline], second[FirstBaseline])
            val height = max(baseline - first[FirstBaseline] + first.height, baseline - second[FirstBaseline] + second.height)
            layout(available, height, mapOf(FirstBaseline to baseline)) {
                first.placeRelative(0, baseline - first[FirstBaseline])
                second.placeRelative(available - second.width, baseline - second[FirstBaseline])
            }
        }
    }

/**
 * Two texts on one baseline with a spacer between them, as [HLComplianceBar] has them, of which the second
 * has the layout priority: it takes what it needs, the first one wraps in the
 * rest.
 */
@Composable
internal fun HLLabelAndValue(modifier: Modifier = Modifier, content: @Composable () -> Unit) = Layout(content, modifier) { (label, value), constraints ->
    val between = HLSpace.sm.roundToPx() * 3
    // Asked how wide it would like to be, it gets no limit.
    val width = if (constraints.hasBoundedWidth) constraints.maxWidth else label.maxIntrinsicWidth(constraints.maxHeight) + between + value.maxIntrinsicWidth(constraints.maxHeight)
    val loose = constraints.copy(minWidth = 0, minHeight = 0)
    // iOS leaves the label as little as one letter and breaks its word there. Whether a value needs that
    // room is a matter of two or three points, and Inter is not San Francisco: here a word stays whole.
    val least = label.minIntrinsicWidth(constraints.maxHeight)
    val second = value.measure(loose.copy(maxWidth = max(0, width - between - least)))
    val first = label.measure(loose.copy(maxWidth = max(0, width - between - second.width)))
    val ascent = max(first[FirstBaseline], second[FirstBaseline])
    val height = max(ascent - first[FirstBaseline] + first.height, ascent - second[FirstBaseline] + second.height)
    layout(width, height, mapOf(FirstBaseline to ascent)) {
        first.placeRelative(0, ascent - first[FirstBaseline])
        second.placeRelative(width - second.width, ascent - second[FirstBaseline])
    }
}

object HLFactGroup {
    /** Gap between two rows of one group. */
    val spacing: Dp get() = HLSpace.xs
}

/** Fact rows that belong together, with the gap of one group between them. */
@Composable
fun HLFactGroup(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) =
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(HLFactGroup.spacing), content = content)
