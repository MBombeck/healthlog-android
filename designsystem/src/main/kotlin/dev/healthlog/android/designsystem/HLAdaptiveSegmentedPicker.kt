package dev.healthlog.android.designsystem

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.heightIn
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.layout.IntrinsicMeasurable
import androidx.compose.ui.layout.IntrinsicMeasureScope
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.Measurable
import androidx.compose.ui.layout.MeasurePolicy
import androidx.compose.ui.layout.MeasureResult
import androidx.compose.ui.layout.MeasureScope
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * A segmented picker that becomes a menu before it cuts a word. A segment is as
 * wide as every other one, so a long label loses its end, and then nobody can
 * read what they pick. Decided on the labels: every segment as wide as the
 * longest one plus the inset. [wraps] lets the word of the menu take a second line.
 */
@Composable
fun <T> HLAdaptiveSegmentedPicker(
    title: String,
    options: List<T>,
    selection: T,
    onSelect: (T) -> Unit,
    label: @Composable (T) -> String,
    modifier: Modifier = Modifier,
    wraps: Boolean = false,
) = ViewThatFits(
    modifier,
    forms = listOf(
        {
            SegmentFitProbe(labels = options.map { label(it) }) {
                SegmentedPicker(options, selection, onSelect, label, Modifier.semantics { contentDescription = title })
            }
        },
        {
            Box(Modifier.heightIn(min = HLHitTarget.minimum), contentAlignment = Alignment.CenterStart) {
                MenuPicker(title, options, selection, onSelect, label, wraps = wraps)
            }
        },
    ),
)

/** The width a segmented control with equal segments needs. [content] fills what it is given; the labels are measured and never shown. */
@Composable
private fun SegmentFitProbe(labels: List<String>, content: @Composable () -> Unit) = Layout(
    content = {
        for (label in labels) {
            Text(label, Modifier.alpha(0f).clearAndSetSemantics {}, Font.system(13.dp, Font.Weight.medium), lineLimit = 1)
        }
        content()
    },
    measurePolicy = SegmentFitProbe,
)

internal object SegmentFitProbe : MeasurePolicy {
    /** On each side of one segment. */
    val segmentPadding: Dp = 4.dp

    /** The outer inset of the control. */
    val controlInset: Dp = 2.dp

    fun requiredWidth(labelWidths: List<Float>): Float = labelWidths.size * ((labelWidths.maxOrNull() ?: 0f) + 2 * segmentPadding.value) + controlInset.value

    override fun MeasureScope.measure(measurables: List<Measurable>, constraints: Constraints): MeasureResult {
        val picker = measurables.last().measure(constraints)
        return layout(picker.width, picker.height) { picker.place(0, 0) }
    }

    /** Asked for its ideal width it says what the segments need, never less. */
    override fun IntrinsicMeasureScope.maxIntrinsicWidth(measurables: List<IntrinsicMeasurable>, height: Int): Int =
        requiredWidth(measurables.dropLast(1).map { it.maxIntrinsicWidth(height).toDp().value }).dp.roundToPx()

    override fun IntrinsicMeasureScope.minIntrinsicWidth(measurables: List<IntrinsicMeasurable>, height: Int): Int = maxIntrinsicWidth(measurables, height)

    // The control has one height; asking the one below would compose it anew.
    override fun IntrinsicMeasureScope.maxIntrinsicHeight(measurables: List<IntrinsicMeasurable>, width: Int): Int = segmentHeight.roundToPx()

    override fun IntrinsicMeasureScope.minIntrinsicHeight(measurables: List<IntrinsicMeasurable>, width: Int): Int = segmentHeight.roundToPx()

    private val segmentHeight: Dp = 32.dp
}

// omitted: selectedLabel, values, labels: the options carry their labels here
// omitted: menuMinimumScale, Menu, size 0.6: MenuPicker cuts its word in the middle or wraps it
// inlined: HLSpace.xs 0 of 1, font hlFootnote 0 of 1: MenuPicker draws its word and the arrows
// inlined: HLMenuSign: MenuPicker draws it
