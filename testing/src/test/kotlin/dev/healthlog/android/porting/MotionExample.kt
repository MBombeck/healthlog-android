package dev.healthlog.android.porting

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.AnchoredDraggableState
import androidx.compose.foundation.gestures.DraggableAnchors
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.anchoredDraggable
import androidx.compose.foundation.gestures.animateTo
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import dev.healthlog.android.designsystem.LocalAccessibilityReduceMotion
import dev.healthlog.android.designsystem.swiftUISmooth
import dev.healthlog.android.designsystem.swiftUISpring
import kotlin.math.roundToInt
import kotlinx.coroutines.flow.filter

// region animation
@Composable
fun HLGlassPeriodSegments(options: List<String>, selection: String, onSelection: (String) -> Unit) {
    val reduceMotion = LocalAccessibilityReduceMotion.current
    val haptics = LocalHapticFeedback.current
    BoxWithConstraints(Modifier.testTag("hl.periodBar").selectableGroup().semantics { contentDescription = "Select time range" }) {
        val segment = maxWidth / options.size
        // matchedGeometryEffect(id: "lens"): one lens that moves, instead of two that swap.
        val lens by animateDpAsState(
            targetValue = segment * options.indexOf(selection),
            animationSpec = if (reduceMotion) snap() else swiftUISpring(response = 0.32, dampingFraction = 0.72),
            label = "lens",
        )
        Box(Modifier.offset(x = lens).width(segment).height(44.dp).background(Color.LightGray, CircleShape).testTag("lens"))
        Row {
            for (option in options) {
                Box(
                    Modifier.testTag("segment.$option").width(segment).height(44.dp).selectable(
                        selected = option == selection,
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        role = Role.Tab,
                        onClick = {
                            if (option != selection) haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
                            onSelection(option)
                        },
                    ),
                    contentAlignment = Alignment.Center,
                ) { BasicText(option) }
            }
        }
    }
}
// endregion

// region transition
@Composable
fun ComplianceHistory(isExpanded: Boolean, content: @Composable () -> Unit) {
    val reduceMotion = LocalAccessibilityReduceMotion.current
    AnimatedVisibility(
        visible = isExpanded,
        // .transition(.opacity.combined(with: .move(edge: .top))) under withAnimation(.smooth(duration: 0.25))
        enter = fadeIn(motion(reduceMotion)) + expandVertically(motion(reduceMotion)),
        exit = fadeOut(motion(reduceMotion)) + shrinkVertically(motion(reduceMotion)),
    ) { content() }
}

private fun <T> motion(reduceMotion: Boolean): FiniteAnimationSpec<T> = if (reduceMotion) snap<T>() else swiftUISmooth(duration = 0.25)
// endregion

// region sheet
/** [closed] is the position below the lower edge. No size lists it. */
enum class PresentationDetent(val fraction: Float) { closed(0f), medium(0.5f), large(1f) }

enum class HLSheetSize(val detents: List<PresentationDetent>) {
    standard(listOf(PresentationDetent.medium, PresentationDetent.large)),
    compact(listOf(PresentationDetent.medium)),
    form(listOf(PresentationDetent.large)),
}

/**
 * `.sheet(item: $item)` with `.presentationDetents`. The caller keeps the item
 * and sets it to null in [onDismiss]; the sheet never closes on its own account.
 */
@Composable
fun <Item : Any> HLSheet(
    item: Item?,
    size: HLSheetSize,
    onDismiss: () -> Unit,
    topInset: Dp = 0.dp,
    content: @Composable (Item) -> Unit,
) {
    if (item == null) return
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val full = with(LocalDensity.current) { (maxHeight - topInset).toPx() }
        val state = remember(item, full) {
            AnchoredDraggableState(
                initialValue = PresentationDetent.closed,
                anchors = DraggableAnchors {
                    (listOf(PresentationDetent.closed) + size.detents).forEach { it at full * (1 - it.fraction) }
                },
            )
        }
        LaunchedEffect(state) {
            state.animateTo(size.detents.first())
            snapshotFlow { state.settledValue }.filter { it == PresentationDetent.closed }.collect { onDismiss() }
        }
        Column(
            Modifier
                .offset { IntOffset(0, (topInset.toPx() + state.requireOffset()).roundToInt()) }
                .fillMaxWidth()
                .height(maxHeight - topInset)
                .background(Color.White, RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp))
                .anchoredDraggable(state, reverseDirection = false, orientation = Orientation.Vertical)
                .testTag("hl.sheet"),
        ) { content(item) }
    }
}
// endregion
