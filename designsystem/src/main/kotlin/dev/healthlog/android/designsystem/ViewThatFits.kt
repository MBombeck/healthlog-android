package dev.healthlog.android.designsystem

import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.IntrinsicMeasurable
import androidx.compose.ui.layout.IntrinsicMeasureScope
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.Measurable
import androidx.compose.ui.layout.MeasurePolicy
import androidx.compose.ui.layout.MeasureResult
import androidx.compose.ui.layout.MeasureScope
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.Constraints
import kotlin.math.roundToInt

/**
 * `ViewThatFits(in: .horizontal)`: the first of [forms] whose width without
 * any wrapping fits, or the last one. Every form is composed, one is placed;
 * the others are taken out of what is read aloud.
 */
@Composable
fun ViewThatFits(modifier: Modifier = Modifier, forms: List<@Composable () -> Unit>) {
    var chosen by remember { mutableIntStateOf(0) }
    Layout(
        content = {
            forms.forEachIndexed { index, form ->
                Box(if (index == chosen) Modifier else Modifier.clearAndSetSemantics {}, contentAlignment = Alignment.Center) { form() }
            }
        },
        modifier = modifier,
        measurePolicy = remember { ViewThatFitsPolicy { chosen = it } },
    )
}

private class ViewThatFitsPolicy(private val choose: (Int) -> Unit) : MeasurePolicy {
    override fun MeasureScope.measure(measurables: List<Measurable>, constraints: Constraints): MeasureResult {
        if (measurables.isEmpty()) return layout(constraints.minWidth, constraints.minHeight) {}
        val index = fitting(measurables, constraints.maxWidth)
        choose(index)
        // All are measured though one is placed. A form that was shown before and is left out now asks to be measured
        // again and again within one frame, and the app stands still.
        val form = measurables.map { it.measure(constraints) }[index]
        return layout(form.width, form.height) { form.place(0, 0) }
    }

    private fun fitting(forms: List<IntrinsicMeasurable>, width: Int): Int {
        if (width == Constraints.Infinity) return 0
        val first = forms.indexOfFirst { it.maxIntrinsicWidth(Constraints.Infinity) <= width }
        return if (first < 0) forms.lastIndex else first
    }

    override fun IntrinsicMeasureScope.maxIntrinsicWidth(measurables: List<IntrinsicMeasurable>, height: Int): Int =
        measurables.firstOrNull()?.maxIntrinsicWidth(height) ?: 0

    override fun IntrinsicMeasureScope.minIntrinsicWidth(measurables: List<IntrinsicMeasurable>, height: Int): Int =
        measurables.minOfOrNull { it.minIntrinsicWidth(height) } ?: 0

    override fun IntrinsicMeasureScope.maxIntrinsicHeight(measurables: List<IntrinsicMeasurable>, width: Int): Int =
        if (measurables.isEmpty()) 0 else measurables[fitting(measurables, width)].maxIntrinsicHeight(width)

    override fun IntrinsicMeasureScope.minIntrinsicHeight(measurables: List<IntrinsicMeasurable>, width: Int): Int =
        if (measurables.isEmpty()) 0 else measurables[fitting(measurables, width)].minIntrinsicHeight(width)
}

/**
 * A narrower ideal width than the content has, so [ViewThatFits] takes a line
 * of text that fits once it has shrunk to [factor] (`HLShrunkIdealWidth`).
 */
@Composable
internal fun HLShrunkIdealWidth(factor: Float, content: @Composable () -> Unit) = Layout(
    content = content,
    measurePolicy = object : MeasurePolicy {
        override fun MeasureScope.measure(measurables: List<Measurable>, constraints: Constraints): MeasureResult {
            val form = measurables.first().measure(constraints)
            return layout(form.width, form.height) { form.place(0, 0) }
        }

        override fun IntrinsicMeasureScope.maxIntrinsicWidth(measurables: List<IntrinsicMeasurable>, height: Int): Int =
            (measurables.first().maxIntrinsicWidth(height) * factor).roundToInt()
    },
)
