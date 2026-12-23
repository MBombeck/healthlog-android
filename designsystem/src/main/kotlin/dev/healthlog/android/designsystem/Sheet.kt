package dev.healthlog.android.designsystem

import android.view.WindowManager
import androidx.compose.animation.core.AnimationSpec
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.snap
import androidx.compose.foundation.MutatorMutex
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.coroutines.launch

/** `PresentationDetent` */
sealed interface PresentationDetent {
    data object Medium : PresentationDetent
    data object Large : PresentationDetent
    data class Height(val height: Dp) : PresentationDetent
}

/** What a sheet and its content tell each other. `.hlSheetPresentation(_:)` sets [size], `@Environment(\.dismiss)` is [dismiss]. */
class HLSheetHost internal constructor(internal val dismiss: () -> Unit) {
    var size: HLSheetSize by mutableStateOf(HLSheetSize.Form)

    /** The detent a sheet moves to on its own. */
    var detent: PresentationDetent? by mutableStateOf(null)

    /** `.interactiveDismissDisabled(_:)` */
    var interactiveDismissDisabled by mutableStateOf(false)

    /** What the system's back does: what the cross of the sheet does, if it has one. */
    internal var requestClose: (() -> Unit)? = null
}

internal val LocalHLSheetHost = compositionLocalOf<HLSheetHost?> { null }

/** `@Environment(\.dismiss)`: leaves the sheet or the page this is read in. */
val LocalDismiss = compositionLocalOf<() -> Unit> { {} }

/** `.sheet(isPresented:)` */
@Composable
fun Sheet(isPresented: Boolean, onDismiss: () -> Unit, content: @Composable () -> Unit) =
    Sheet(if (isPresented) Unit else null, onDismiss) { content() }

/**
 * `.sheet(item:)`: the caller owns [item] and sets it to null in [onDismiss].
 * The content decides how high the sheet stands ([HLSheetScaffold] or
 * [HlSheetPresentation]). It is a window of its own, so it lies over
 * everything the app shows, and can hold another sheet.
 */
@Composable
fun <Item : Any> Sheet(item: Item?, onDismiss: () -> Unit, content: @Composable (Item) -> Unit) {
    // The item outlasts its state until the sheet has slid away.
    var shown by remember { mutableStateOf(item) }
    if (item != null) shown = item
    val current = shown ?: return
    SheetWindow(isClosing = item == null, onClosed = {
        shown = null
        if (item != null) onDismiss()
    }) { content(current) }
}

@Composable
private fun SheetWindow(isClosing: Boolean, onClosed: () -> Unit, content: @Composable () -> Unit) {
    val density = LocalDensity.current
    // Read outside the new window, which has no insets of its own before it is laid out.
    val statusBar = with(density) { WindowInsets.statusBars.getTop(this).toDp() }
    val scope = rememberCoroutineScope()
    val travel = remember { SheetTravel() }
    val whenClosed by rememberUpdatedState(onClosed)
    val slide = hlAnimation(swiftUISpring<Float>(response = 0.42, dampingFraction = 0.92))
    val host = remember {
        HLSheetHost(dismiss = {
            scope.launch {
                travel.moveTo(travel.closed, slide)
                whenClosed()
            }
        })
    }
    Dialog(
        onDismissRequest = { host.requestClose?.invoke() ?: if (host.interactiveDismissDisabled) Unit else host.dismiss() },
        properties = DialogProperties(dismissOnClickOutside = false, usePlatformDefaultWidth = false, decorFitsSystemWindows = false),
    ) {
        val window = (LocalView.current.parent as? DialogWindowProvider)?.window
        SideEffect {
            // The sheet draws its own shade and its own motion.
            window?.clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
            window?.setWindowAnimations(0)
            window?.setLayout(WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT)
        }
        BoxWithConstraints(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
            val total = with(density) { maxHeight.toPx() }
            val top = with(density) { (statusBar + SheetMetrics.topGap).toPx() }
            val detents = host.size.detents
            travel.lay(detents.associateWith { with(density) { it.top(total.toDp(), top.toDp()).toPx() } }, total)

            LaunchedEffect(isClosing) {
                if (isClosing) {
                    travel.moveTo(travel.closed, slide)
                    onClosed()
                } else {
                    travel.moveTo(travel.first, slide)
                }
            }
            // A size that changes while the sheet stands (its content was measured, the window turned) moves it there.
            LaunchedEffect(detents, host.detent, total, top) {
                if (travel.isOpen) travel.moveTo(host.detent?.let(travel::place) ?: travel.nearest(travel.offset), slide)
            }

            Box(
                Modifier
                    .fillMaxSize()
                    .drawBehind { drawRect(Color.Black, alpha = 0.22f * travel.shade) }
                    .clearAndSetSemantics {}
                    .pointerInput(Unit) { detectTapGestures { if (!host.interactiveDismissDisabled) host.dismiss() } },
            )

            val settle: suspend (Float) -> Unit = { velocity ->
                val target = travel.target(velocity, mayClose = !host.interactiveDismissDisabled)
                if (target == travel.closed) host.dismiss() else travel.moveTo(target, slide, velocity)
            }
            // A sheet that is not at its full height floats with a gap around it, as since iOS 26.
            val gap = with(density) { (SheetMetrics.floatingGap.toPx() * travel.floating(top)).toDp() }
            Box(
                Modifier
                    .offset { IntOffset(0, travel.offset.roundToInt()) }
                    .widthIn(max = HLLayout.readableWidth)
                    .fillMaxWidth()
                    .height(with(density) { (total - travel.offset.coerceAtMost(travel.lowest)).coerceAtLeast(0f).toDp() })
                    .padding(start = gap, end = gap, bottom = gap)
                    .clip(RoundedRectangle(SheetMetrics.cornerRadius))
                    .background(HLSurface.primary)
                    .draggable(
                        rememberDraggableState { travel.drag(it, mayClose = !host.interactiveDismissDisabled) },
                        Orientation.Vertical,
                        onDragStopped = { settle(it) },
                    )
                    .nestedScroll(remember(host) { SheetScroll(travel, settle) { !host.interactiveDismissDisabled } }),
            ) {
                CompositionLocalProvider(LocalHLSheetHost provides host, LocalDismiss provides host.dismiss) {
                    // Glass in the sheet looks through the sheet's own content.
                    HLGlassScope(content)
                }
                Box(
                    Modifier
                        .align(Alignment.TopCenter)
                        .padding(top = 5.dp)
                        .size(36.dp, 5.dp)
                        .background(SystemColor.tertiaryLabel, Capsule)
                        .clearAndSetSemantics {},
                )
            }
        }
    }
}

/** Measures of the sheet the system draws on iOS. */
internal object SheetMetrics {
    /** From the status bar to the upper edge of a sheet at full height. */
    val topGap: Dp = 8.dp
    val floatingGap: Dp = 8.dp
    val cornerRadius: Dp = 38.dp
}

private fun PresentationDetent.top(total: Dp, top: Dp): Dp = when (this) {
    PresentationDetent.Large -> top
    PresentationDetent.Medium -> maxOf(top, total / 2)
    is PresentationDetent.Height -> maxOf(top, total - height)
}

/** Where the upper edge of the sheet stands, in pixels from the top of the window. */
private class SheetTravel {
    var offset by mutableFloatStateOf(Float.MAX_VALUE)
        private set
    var closed by mutableFloatStateOf(0f)
        private set
    var isOpen by mutableStateOf(false)
        private set
    private var places by mutableStateOf<Map<PresentationDetent, Float>>(emptyMap())
    private val mutex = MutatorMutex()

    val first: Float get() = places.values.first()
    private val highest: Float get() = places.values.min()
    val lowest: Float get() = places.values.max()

    /** 0 closed, 1 open. */
    val shade: Float get() = if (closed <= highest) 0f else ((closed - offset) / (closed - lowest).coerceAtLeast(1f)).coerceIn(0f, 1f)

    fun place(detent: PresentationDetent): Float? = places[detent]

    /** 1 at any lower stop, 0 at [top], the full height. */
    fun floating(top: Float): Float = ((offset - top) / 200f).coerceIn(0f, 1f)

    fun lay(places: Map<PresentationDetent, Float>, closed: Float) {
        if (this.closed != closed) this.closed = closed
        if (this.places != places) this.places = places
        if (offset == Float.MAX_VALUE) offset = closed
    }

    fun nearest(offset: Float): Float = places.values.minBy { abs(it - offset) }

    /** Moves with the finger and says how much of it was used. Below the lowest stop a sheet that must stay gives only a little. */
    fun drag(delta: Float, mayClose: Boolean): Float {
        val before = offset
        val resisted = if (!mayClose && delta > 0 && offset >= lowest) delta * 0.15f else delta
        offset = (offset + resisted).coerceIn(highest, closed)
        return if (offset == before) 0f else delta
    }

    fun target(velocity: Float, mayClose: Boolean): Float {
        // Where the sheet would come to rest, a fifth of a second on.
        val rest = offset + velocity * 0.2f
        val stops = places.values + if (mayClose) listOf(closed) else emptyList()
        return stops.minBy { abs(it - rest) }
    }

    suspend fun moveTo(target: Float, spec: AnimationSpec<Float>, velocity: Float = 0f) = mutex.mutate {
        isOpen = target != closed
        animate(offset, target, velocity, if (offset == target) snap() else spec) { value, _ -> offset = value }
    }
}

/** A list in the sheet: pulled up it first raises the sheet, pulled down at its start it lowers it. */
private class SheetScroll(
    private val travel: SheetTravel,
    private val settle: suspend (Float) -> Unit,
    private val mayClose: () -> Boolean,
) : NestedScrollConnection {
    private var moved = false

    override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
        if (available.y >= 0 || source != NestedScrollSource.UserInput) return Offset.Zero
        return used(travel.drag(available.y, mayClose()))
    }

    override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
        if (available.y <= 0 || source != NestedScrollSource.UserInput) return Offset.Zero
        return used(travel.drag(available.y, mayClose()))
    }

    override suspend fun onPreFling(available: Velocity): Velocity {
        if (!moved) return Velocity.Zero
        moved = false
        settle(available.y)
        return available
    }

    private fun used(y: Float): Offset {
        if (y != 0f) moved = true
        return Offset(0f, y)
    }
}
