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
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.Measurable
import androidx.compose.ui.layout.MeasurePolicy
import androidx.compose.ui.layout.MeasureResult
import androidx.compose.ui.layout.MeasureScope
import androidx.compose.ui.layout.ParentDataModifier
import androidx.compose.ui.semantics.isTraversalGroup
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.traversalIndex
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** The column a block of an [HLPageFlow] stands in once the page has two. */
enum class HLPageColumnSide { leading, trailing }

/**
 * The blocks of a page whose order belongs to the person: one column in exactly
 * that order on a phone, two equal columns from two modules on, each keeping
 * the order among its own blocks. A block names its column with [HlPageColumn].
 */
@Composable
fun HLPageFlow(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    val typeSize = LocalDynamicTypeSize.current
    Layout(content, modifier.fillMaxWidth().semantics { isTraversalGroup = true }, remember(typeSize) { HLPageFlowPolicy(typeSize) })
}

/** `.hlPageColumn(_:)`: puts a block into a column. It may draw several elements (a header and its card) or none; an empty one takes no gap. */
@Composable
fun HlPageColumn(side: HLPageColumnSide, content: @Composable ColumnScope.() -> Unit) {
    val pageWidth = LocalHlPageContentWidth.current.value
    val isPair = pageWidth != null && HLPageColumns.pair.arrangement(pageWidth, LocalDynamicTypeSize.current) == HLPageColumns.Arrangement.sideBySide
    HlContainerGap(HLLayout.cardGap) {
        Column(
            HLPageColumnKey(side).semantics {
                isTraversalGroup = true
                // Side by side the leading column is read to its end first.
                traversalIndex = if (isPair && side == HLPageColumnSide.leading) -1f else 0f
            },
            Arrangement.spacedBy(HLLayout.cardGap),
            content = content,
        )
    }
}

private data class HLPageColumnKey(val side: HLPageColumnSide) : ParentDataModifier {
    override fun Density.modifyParentData(parentData: Any?): Any = this@HLPageColumnKey
}

/** Where the blocks stand, without a view. */
internal object HLPageFlowLayout {
    data class Block(val side: HLPageColumnSide, val height: Float)

    /** The least the shorter column holds of the longer one's height. */
    const val minimumColumnShare = 0.25f

    /** Two columns only where the page has room for two and both carry something: a column with little more than a heading beside a full one is a hole. */
    fun isPair(blocks: List<Block>, width: Dp, dynamicTypeSize: DynamicTypeSize = DynamicTypeSize.large): Boolean {
        if (HLPageColumns.pair.arrangement(width, dynamicTypeSize) != HLPageColumns.Arrangement.sideBySide) return false
        fun height(side: HLPageColumnSide) = blocks.filter { it.side == side && it.height > 0 }.sumOf { it.height.toDouble() }
        val (leading, trailing) = height(HLPageColumnSide.leading) to height(HLPageColumnSide.trailing)
        return minOf(leading, trailing) > 0 && minOf(leading, trailing) >= maxOf(leading, trailing) * minimumColumnShare
    }

    /** The top of every block and the height of the whole, [gap] between two blocks of a column. An empty block takes no gap. */
    fun positions(blocks: List<Block>, isPair: Boolean, gap: Float = HLLayout.cardGap.value): Pair<List<Float>, Float> {
        val next = mutableMapOf<HLPageColumnSide, Float>()
        var bottom = 0f
        val tops = blocks.map { block ->
            val column = if (isPair) block.side else HLPageColumnSide.leading
            val top = next[column] ?: 0f
            if (block.height > 0) {
                bottom = maxOf(bottom, top + block.height)
                next[column] = top + block.height + gap
            }
            top
        }
        return tops to bottom
    }
}

/**
 * Places the blocks from the width it is offered. Compose measures a block once,
 * so a page wide enough for two is measured for two; if the rule then says one
 * column, the next pass measures it for one, until its width or its blocks change.
 */
private class HLPageFlowPolicy(private val typeSize: DynamicTypeSize) : MeasurePolicy {
    private data class Situation(val width: Int, val filled: List<Boolean>)

    private var standsAlone by mutableStateOf<Situation?>(null)

    private fun sideOf(measurable: Measurable) = (measurable.parentData as? HLPageColumnKey)?.side ?: HLPageColumnSide.leading

    override fun MeasureScope.measure(measurables: List<Measurable>, constraints: Constraints): MeasureResult {
        val width = constraints.maxWidth
        val hasRoom = HLPageColumns.pair.arrangement(width.toDp(), typeSize) == HLPageColumns.Arrangement.sideBySide
        val alone = standsAlone
        val triesPair = hasRoom && alone?.width != width
        val columnWidth = if (triesPair) HLPageColumns.columnWidth(width.toDp()).roundToPx() else width
        val children = measurables.map { it.measure(Constraints.fixedWidth(columnWidth)) }
        val blocks = children.mapIndexed { index, child -> HLPageFlowLayout.Block(sideOf(measurables[index]), child.height.toFloat()) }
        val isPair = triesPair && HLPageFlowLayout.isPair(blocks, width.toDp(), typeSize)
        val situation = Situation(width, blocks.map { it.height > 0 })
        // One column after all, or other blocks than those it was decided for.
        if (triesPair && !isPair) standsAlone = situation else if (hasRoom && alone?.width == width && alone != situation) standsAlone = null
        val gap = HLLayout.cardGap.roundToPx()
        val (tops, height) = HLPageFlowLayout.positions(blocks, isPair, gap.toFloat())
        return layout(width, height.toInt()) {
            children.forEachIndexed { index, child ->
                child.placeRelative(if (isPair && blocks[index].side == HLPageColumnSide.trailing) columnWidth + gap else 0, tops[index].toInt())
            }
        }
    }
}

// inlined: sizeThatFits, placeSubviews, resolve, Resolved, tops: HLPageFlowPolicy
// omitted: HLPageColumnModifier: HlPageColumn
