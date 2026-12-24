package dev.healthlog.android.designsystem

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.FirstBaseline
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import kotlin.math.max

object HLFactRow {
    val labelRole: HLTextRole = HLTextRole.rowTitle
    val valueRole: HLTextRole = HLTextRole.rowValue
    val detailRole: HLTextRole = HLTextRole.rowSubtitle
}

/**
 * A label and its value on one line: "Last intake … today, 08:05". Both in the
 * content ink, the value one weight heavier. At the accessibility sizes the
 * value moves under its label. Several rows stand in an [HLFactGroup].
 * [valueTint] is the `.foregroundStyle` a caller gives the value. [detail] is a
 * quieter second line under the value: the practice of a doctor.
 */
@Composable
fun HLFactRow(label: String, value: String, modifier: Modifier = Modifier, valueTint: Color = HLFactRow.valueRole.color, detail: String? = null) {
    val merged = modifier.fillMaxWidth().semantics(mergeDescendants = true) {}
    if (LocalDynamicTypeSize.current.isAccessibilitySize) {
        Column(merged, verticalArrangement = Arrangement.spacedBy(HLSpace.xxs)) {
            Text(label, HLFactRow.labelRole)
            Text(value, HLFactRow.valueRole, status = valueTint)
            if (detail != null) Text(detail, HLFactRow.detailRole)
        }
    } else {
        HLLabelAndValue(merged) {
            Text(label, HLFactRow.labelRole)
            Column(horizontalAlignment = Alignment.End) {
                Text(value, HLFactRow.valueRole, status = valueTint, multilineTextAlignment = TextAlign.End)
                if (detail != null) Text(detail, HLFactRow.detailRole, multilineTextAlignment = TextAlign.End)
            }
        }
    }
}

/**
 * Two texts on one baseline with a spacer between them, of which the second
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
