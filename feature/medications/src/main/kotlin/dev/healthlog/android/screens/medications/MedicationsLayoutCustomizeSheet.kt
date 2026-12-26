package dev.healthlog.android.screens.medications

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationSpec
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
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
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import dev.healthlog.android.designsystem.Font
import dev.healthlog.android.designsystem.HLForm
import dev.healthlog.android.designsystem.HLHitTarget
import dev.healthlog.android.designsystem.HLRow
import dev.healthlog.android.designsystem.HLRowDetail
import dev.healthlog.android.designsystem.HLRowGlyph
import dev.healthlog.android.designsystem.HLSectionHeader
import dev.healthlog.android.designsystem.HLSheetAction
import dev.healthlog.android.designsystem.HLSheetScaffold
import dev.healthlog.android.designsystem.HLSpace
import dev.healthlog.android.designsystem.HLText
import dev.healthlog.android.designsystem.Image
import dev.healthlog.android.designsystem.Section
import dev.healthlog.android.designsystem.hlAnimation
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.designsystem.swiftUISmooth
import dev.healthlog.android.models.Medication
import dev.healthlog.android.models.shownDose
import dev.healthlog.android.stores.MedicationVisibilityOrder
import dev.healthlog.android.stores.MedicationVisibilityStore
import dev.healthlog.android.stores.MedicationsStore
import dev.healthlog.android.stores.activeMedications
import dev.healthlog.android.stores.setListOrder
import dev.healthlog.android.stores.visibleActiveMedications
import dev.healthlog.android.util.Task
import kotlin.math.abs
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

/** The order of the cards. The hidden ones keep their place among the rest. */
@Composable
fun MedicationsLayoutCustomizeSheet(store: MedicationsStore, visibility: MedicationVisibilityStore) =
    HLSheetScaffold(localizedString("med.layout.customize.title"), action = HLSheetAction.done()) {
        val hidden = visibility.hiddenIDs
        val medications = store.visibleActiveMedications(hiding = hidden)
        val scrollState = rememberScrollState()
        HLForm(scrollState = scrollState) {
            if (medications.isNotEmpty()) {
                Section(header = { HLSectionHeader(localizedString("med.layout.order.section.header")) }) {
                    ReorderableRows(medications, scrollState) { visible ->
                        val order = MedicationVisibilityOrder.merged(store.activeMedications.map { it.id }, visible, hidden)
                        Task { store.setListOrder(order) }
                    }
                }
            }
        }
    }

/** One row, as far as it is away from its place. */
private class DraggedRow {
    val shift = Animatable(0f)
    var height = 0
}

/** What the finger holds, and the order the rows stand in meanwhile. */
private class ReorderState(ids: List<String>) {
    var order by mutableStateOf(ids)
    var held by mutableStateOf<String?>(null)

    /** How far the finger has the held row from its place. */
    var distance by mutableFloatStateOf(0f)
    val rows = ids.associateWith { DraggedRow() }

    /** The lower edge of the held row in the window, for the scrolling at the edges. */
    var heldBottom by mutableFloatStateOf(0f)

    fun row(id: String): DraggedRow = rows.getValue(id)

    /** Past the middle of a neighbour the two change places, and the neighbour glides into the free one. */
    fun drag(id: String, by: Float, scope: CoroutineScope, animation: AnimationSpec<Float>): Boolean {
        distance += by
        val direction = if (distance > 0) 1 else -1
        val next = order.getOrNull(order.indexOf(id) + direction)
        if (next == null || abs(distance) < row(next).height / 2f) return false
        distance -= direction * row(next).height
        move(id, direction, scope, animation)
        return true
    }

    fun move(id: String, direction: Int, scope: CoroutineScope, animation: AnimationSpec<Float>) {
        val index = order.indexOf(id)
        val next = order.getOrNull(index + direction) ?: return
        order = order.toMutableList().apply { add(index + direction, removeAt(index)) }
        scope.launch {
            row(next).shift.snapTo(direction * row(id).height.toFloat())
            row(next).shift.animateTo(0f, animation)
        }
    }
}

/** `List { ForEach { } .onMove { } }` in edit mode: the handle at the end of a row moves it. */
@Composable
private fun ReorderableRows(medications: List<Medication>, scrollState: ScrollState, onMove: (List<String>) -> Unit) {
    val ids = medications.map { it.id }
    // The store answers a move with the new order. The rows stand there already, and one of them may still glide.
    val state = remember(ids.toSet()) { ReorderState(ids) }
    LaunchedEffect(ids) { if (state.held == null) state.order = ids }
    val scope = rememberCoroutineScope()
    val haptics = LocalHapticFeedback.current
    val animation by rememberUpdatedState(hlAnimation<Float>(swiftUISmooth(0.3)))
    val moved by rememberUpdatedState(onMove)
    val up = localizedString("Move up")
    val down = localizedString("Move down")
    EdgeScrolling(state, scrollState, scope, animation)
    Column(Modifier.fillMaxWidth()) {
        for (id in state.order) {
            key(id) {
                val medication = medications.first { it.id == id }
                val row = state.row(id)
                Row(
                    Modifier
                        .fillMaxWidth()
                        .zIndex(if (state.held == id) 1f else 0f)
                        .offset { IntOffset(0, (row.shift.value + if (state.held == id) state.distance else 0f).toInt()) }
                        .onSizeChanged { row.height = it.height }
                        .onGloballyPositioned { if (state.held == id) state.heldBottom = it.positionInWindow().y + it.size.height }
                        .padding(vertical = HLSpace.xs),
                    horizontalArrangement = Arrangement.spacedBy(HLSpace.sm),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    HLRow(
                        medication.name,
                        // The handle needs a finger; a screen reader gets the two steps.
                        Modifier.weight(1f).semantics(mergeDescendants = true) {
                            contentDescription = medication.name
                            customActions = listOf(up to -1, down to 1).map { (title, direction) ->
                                CustomAccessibilityAction(title) {
                                    state.move(id, direction, scope, animation)
                                    moved(state.order)
                                    true
                                }
                            }
                        },
                        detail = HLRowDetail.text(medication.shownDose.trim()),
                        leading = { HLRowGlyph("pills.fill") },
                    )
                    Box(
                        Modifier
                            .size(HLHitTarget.minimum)
                            .testTag("medications.layout.handle.$id")
                            .pointerInput(state, id) {
                                detectVerticalDragGestures(
                                    onDragStart = {
                                        state.held = id
                                        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                    },
                                    onDragEnd = { drop(state, id, scope, animation, moved) },
                                    onDragCancel = { drop(state, id, scope, animation, moved) },
                                ) { change, amount ->
                                    change.consume()
                                    if (state.drag(id, amount, scope, animation)) haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
                                }
                            },
                        contentAlignment = Alignment.Center,
                    ) { Image("line.3.horizontal", font = Font.hlBody, foregroundStyle = HLText.tertiary) }
                }
            }
        }
    }
}

/** As the list of the system does: with the row at the upper or the lower edge the page moves on under it, faster the further it is out. */
@Composable
private fun EdgeScrolling(state: ReorderState, scrollState: ScrollState, scope: CoroutineScope, animation: AnimationSpec<Float>) {
    val held = state.held ?: return
    val windowHeight = LocalWindowInfo.current.containerSize.height
    val zone = with(LocalDensity.current) { 88.dp.toPx() }
    val step = with(LocalDensity.current) { 12.dp.toPx() }
    // -1 at the upper edge, 1 at the lower one.
    fun pull(): Float {
        val top = state.heldBottom - state.row(held).height
        val out = when {
            state.heldBottom > windowHeight - zone -> state.heldBottom - (windowHeight - zone)
            // The bar of the sheet and the status bar above it.
            top < zone * 2 -> top - zone * 2
            else -> 0f
        }
        return (out / zone).coerceIn(-1f, 1f)
    }
    LaunchedEffect(held) {
        snapshotFlow { pull() != 0f }.collectLatest { isAtEdge ->
            while (isAtEdge) {
                withFrameNanos {}
                val moved = scrollState.scrollBy(pull() * step)
                // The end of the list.
                if (moved == 0f) break
                // The page moved under the finger, so the row has to go the same way to stay with it.
                state.drag(held, moved, scope, animation)
            }
        }
    }
}

/** The order counts from the moment the row is let go. It is saved by the app, not by the sheet, which may close while the row still settles. */
private fun drop(state: ReorderState, id: String, scope: CoroutineScope, animation: AnimationSpec<Float>, onMove: (List<String>) -> Unit) {
    onMove(state.order)
    scope.launch {
        state.row(id).shift.snapTo(state.distance)
        state.held = null
        state.distance = 0f
        state.row(id).shift.animateTo(0f, animation)
    }
}
