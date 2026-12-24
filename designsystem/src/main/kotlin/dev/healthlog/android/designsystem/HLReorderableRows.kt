package dev.healthlog.android.designsystem

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationSpec
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.ScrollableState
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlin.math.abs

private class DraggedRow {
    val shift = Animatable(0f)
    var height = 0
}

/** Which row a finger holds, how far it moved it, and the order the rows stand in until it lets go. */
private class ReorderState<Item : Any>(order: List<Item>) {
    var order by mutableStateOf(order)
    var held: Item? by mutableStateOf(null)
    var distance by mutableFloatStateOf(0f)
    var heldBottom by mutableFloatStateOf(0f)
    private val rows = order.associateWith { DraggedRow() }

    fun row(of: Item): DraggedRow = rows.getValue(of)

    /** Past the middle of a neighbour the two change places, and the neighbour glides into the free one. */
    fun drag(item: Item, by: Float, scope: CoroutineScope, animation: AnimationSpec<Float>): Boolean {
        distance += by
        val direction = if (distance > 0) 1 else -1
        val next = order.getOrNull(order.indexOf(item) + direction)
        if (next == null || abs(distance) < row(next).height / 2f) return false
        distance -= direction * row(next).height
        move(item, direction, scope, animation)
        return true
    }

    fun move(item: Item, direction: Int, scope: CoroutineScope, animation: AnimationSpec<Float>): Boolean {
        val index = order.indexOf(item)
        val next = order.getOrNull(index + direction) ?: return false
        order = order.toMutableList().apply { add(index + direction, removeAt(index)) }
        scope.launch {
            row(next).shift.snapTo(direction * row(item).height.toFloat())
            row(next).shift.animateTo(0f, animation)
        }
        return true
    }
}

/**
 * `Section { ForEach { }.onMove { } }` in edit mode, on the surface of a form's
 * section: the handle at the end of a row moves it, and [onMove] gets the new
 * order when it is let go. A screen reader moves a row by one step at a time.
 *
 * @param scroll the list around it, which moves on while a row is held at its edge
 * @param row draws the item at its rank, 1 first, with the handle as its trailing control
 */
@Composable
fun <Item : Any> HLReorderableRows(
    items: List<Item>,
    key: (Item) -> Any,
    onMove: (List<Item>) -> Unit,
    scroll: ScrollableState,
    modifier: Modifier = Modifier,
    row: @Composable (rank: Int, item: Item, handle: @Composable () -> Unit) -> Unit,
) {
    // The store answers a move with the new order. The rows stand there already, and one of them may still glide.
    val state = remember(items.toSet()) { ReorderState(items) }
    LaunchedEffect(items) { if (state.held == null) state.order = items }
    val scope = rememberCoroutineScope()
    val animation by rememberUpdatedState(hlAnimation<Float>(swiftUISmooth(0.3)))
    val moved by rememberUpdatedState(onMove)
    val steps = listOf(localizedString("Move up") to -1, localizedString("Move down") to 1)
    EdgeScrolling(state, scroll, scope, animation)
    Column(modifier.fillMaxWidth().clip(RoundedRectangle(HLFormRowMetrics.sectionRadius)).background(HLSurface.secondary)) {
        state.order.forEachIndexed { index, item ->
            key(key(item)) {
                val dragged = state.row(of = item)
                Box(
                    Modifier
                        .fillMaxWidth()
                        .zIndex(if (state.held == item) 1f else 0f)
                        .offset { IntOffset(0, (dragged.shift.value + if (state.held == item) state.distance else 0f).toInt()) }
                        .background(if (state.held == item) HLSurface.tertiary else HLSurface.secondary)
                        .onSizeChanged { dragged.height = it.height }
                        .onGloballyPositioned { if (state.held == item) state.heldBottom = it.positionInWindow().y + it.size.height }
                        .heightIn(min = HLLayout.rowPitch)
                        .padding(HLFormRowMetrics.insets)
                        .semantics(mergeDescendants = true) {
                            customActions = steps.map { (title, direction) ->
                                CustomAccessibilityAction(title) { state.move(item, direction, scope, animation).also { if (it) moved(state.order) } }
                            }
                        },
                    Alignment.CenterStart,
                ) { row(index + 1, item) { Handle(state, item, scope, animation) { moved(it) } } }
            }
        }
    }
}

@Composable
private fun <Item : Any> Handle(state: ReorderState<Item>, item: Item, scope: CoroutineScope, animation: AnimationSpec<Float>, onMove: (List<Item>) -> Unit) {
    val haptics = LocalHapticFeedback.current
    val glide by rememberUpdatedState(animation)
    val moved by rememberUpdatedState(onMove)
    fun drop() {
        moved(state.order)
        scope.launch {
            state.row(of = item).shift.snapTo(state.distance)
            state.held = null
            state.distance = 0f
            state.row(of = item).shift.animateTo(0f, glide)
        }
    }
    Box(
        Modifier.size(HLHitTarget.minimum).pointerInput(state, item) {
            detectVerticalDragGestures(
                onDragStart = {
                    state.held = item
                    haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                },
                onDragEnd = ::drop,
                onDragCancel = ::drop,
            ) { change, amount ->
                change.consume()
                if (state.drag(item, amount, scope, glide)) haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
            }
        },
        Alignment.Center,
    ) { Image("line.3.horizontal", font = Font.hlBody, foregroundStyle = HLText.tertiary) }
}

/** With the held row at the upper or the lower edge the page moves on under it, faster the further it is out. */
@Composable
private fun <Item : Any> EdgeScrolling(state: ReorderState<Item>, scroll: ScrollableState, scope: CoroutineScope, animation: AnimationSpec<Float>) {
    val held = state.held ?: return
    val windowHeight = LocalWindowInfo.current.containerSize.height
    val zone = with(LocalDensity.current) { 88.dp.toPx() }
    val step = with(LocalDensity.current) { 12.dp.toPx() }

    // -1 at the upper edge, 1 at the lower one.
    fun pull(): Float {
        val top = state.heldBottom - state.row(of = held).height
        val out = when {
            state.heldBottom > windowHeight - zone -> state.heldBottom - (windowHeight - zone)
            // The bar of the page and the status bar above it.
            top < zone * 2 -> top - zone * 2
            else -> 0f
        }
        return (out / zone).coerceIn(-1f, 1f)
    }
    LaunchedEffect(held) {
        snapshotFlow { pull() != 0f }.collectLatest { isAtEdge ->
            while (isAtEdge) {
                withFrameNanos {}
                val moved = scroll.scrollBy(pull() * step)
                if (moved == 0f) break
                // The page moved under the finger, so the row has to go the same way to stay with it.
                state.drag(held, moved, scope, animation)
            }
        }
    }
}
