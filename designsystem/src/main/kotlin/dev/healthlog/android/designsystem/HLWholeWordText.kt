package dev.healthlog.android.designsystem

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
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.text
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import kotlin.math.max
import kotlin.math.min

internal object HLWholeWordText {
    /** How far a single word may shrink before it would be cut. */
    const val minimumScale = 0.5f

    /** The words of [text], split at whitespace; a run of spaces is one gap. */
    fun words(text: String): List<String> = text.split(Regex("\\s+")).filter { it.isNotEmpty() }
}

/**
 * Prose that never breaks inside a word: a word that does not fit the rest of
 * a line moves to the next one whole, one wider than the line shrinks to fit.
 * It is read as one sentence.
 */
@Composable
internal fun HLWholeWordText(text: String, modifier: Modifier = Modifier, font: Font = Font.hlBody, alignment: Alignment.Horizontal = Alignment.Start) {
    Layout(
        content = {
            // Two probes give the width of one space in this font.
            Text("a a", font = font)
            Text("aa", font = font)
            for (word in HLWholeWordText.words(text)) Text(word, font = font, lineLimit = 1, minimumScaleFactor = HLWholeWordText.minimumScale)
        },
        modifier = modifier.clearAndSetSemantics { this.text = AnnotatedString(text) },
        measurePolicy = HLWordFlowLayout(alignment),
    )
}

/** Lays words out in lines, breaking only between them. The first two children are the space probes. */
internal data class HLWordFlowLayout(private val alignment: Alignment.Horizontal) : MeasurePolicy {
    override fun MeasureScope.measure(measurables: List<Measurable>, constraints: Constraints): MeasureResult {
        val (space, sizes) = sizes(measurables)
        val ideal = ideal(space, sizes)
        val width = if (constraints.hasBoundedWidth) constraints.maxWidth else ideal
        val frames = frames(sizes, min(width, max(ideal, constraints.minWidth)), space, alignment)
        val words = measurables.drop(2).zip(frames) { word, frame -> word.measure(Constraints(maxWidth = max(frame.width, 1))) }
        val used = max(constraints.minWidth, min(width, max(ideal, 0)))
        return layout(used, max(constraints.minHeight, frames.maxOfOrNull { it.bottom } ?: 0)) {
            words.forEachIndexed { index, word -> word.placeRelative(frames[index].left, frames[index].top) }
        }
    }

    override fun IntrinsicMeasureScope.maxIntrinsicWidth(measurables: List<IntrinsicMeasurable>, height: Int): Int =
        sizes(measurables).let { (space, sizes) -> ideal(space, sizes) }

    override fun IntrinsicMeasureScope.minIntrinsicWidth(measurables: List<IntrinsicMeasurable>, height: Int): Int = 0

    override fun IntrinsicMeasureScope.minIntrinsicHeight(measurables: List<IntrinsicMeasurable>, width: Int): Int =
        sizes(measurables).let { (space, sizes) -> frames(sizes, width, space, alignment).maxOfOrNull { it.bottom } ?: 0 }

    override fun IntrinsicMeasureScope.maxIntrinsicHeight(measurables: List<IntrinsicMeasurable>, width: Int): Int = minIntrinsicHeight(measurables, width)

    private fun sizes(children: List<IntrinsicMeasurable>): Pair<Int, List<IntSize>> {
        val space = max(children[0].maxIntrinsicWidth(Constraints.Infinity) - children[1].maxIntrinsicWidth(Constraints.Infinity), 0)
        return space to children.drop(2).map {
            val width = it.maxIntrinsicWidth(Constraints.Infinity)
            IntSize(width, it.minIntrinsicHeight(width))
        }
    }

    private fun ideal(space: Int, sizes: List<IntSize>): Int = sizes.sumOf { it.width } + space * max(sizes.size - 1, 0)

    companion object {
        /** The frames of words of [sizes] in lines of [width]. A word wider than the line keeps a line of its own. */
        fun frames(sizes: List<IntSize>, width: Int, space: Int, alignment: Alignment.Horizontal = Alignment.Start): List<IntRect> {
            val lines = mutableListOf(mutableListOf<Int>())
            var lineWidth = 0
            sizes.forEachIndexed { index, size ->
                val word = min(size.width, width)
                val needed = if (lines.last().isEmpty()) word else lineWidth + space + word
                if (needed > width && lines.last().isNotEmpty()) {
                    lines += mutableListOf(index)
                    lineWidth = word
                } else {
                    lines.last() += index
                    lineWidth = needed
                }
            }
            val frames = MutableList(sizes.size) { IntRect.Zero }
            var y = 0
            for (line in lines) {
                if (line.isEmpty()) continue
                val height = line.maxOf { sizes[it].height }
                val used = line.sumOf { min(sizes[it].width, width) } + space * (line.size - 1)
                var x = max(alignment.align(used, width, androidx.compose.ui.unit.LayoutDirection.Ltr), 0)
                for (index in line) {
                    val word = min(sizes[index].width, width)
                    val top = y + (height - sizes[index].height) / 2
                    frames[index] = IntRect(x, top, x + word, top + sizes[index].height)
                    x += word + space
                }
                y += height
            }
            return frames
        }
    }
}
