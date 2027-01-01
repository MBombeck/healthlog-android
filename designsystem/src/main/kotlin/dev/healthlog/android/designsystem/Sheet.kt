package dev.healthlog.android.designsystem

import android.view.WindowManager
import androidx.activity.compose.PredictiveBackHandler
import androidx.compose.animation.core.AnimationSpec
import androidx.compose.animation.core.EaseOut
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.tappableElement
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.GraphicsLayerScope
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTagsAsResourceId
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.lerp
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import dev.healthlog.android.util.ProfileTimeZoneBox
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch

/** `PresentationDetent` */
sealed interface PresentationDetent {
    data object Medium : PresentationDetent
    data object Large : PresentationDetent
    data class Height(val height: Dp) : PresentationDetent
}

/** What a sheet and its content tell each other. `.hlSheetPresentation(_:)` sets [size], `@Environment(\.dismiss)` is [dismiss]. */
class HLSheetHost internal constructor(internal val source: SheetSource, internal val dismiss: () -> Unit) {
    var size: HLSheetSize by mutableStateOf(HLSheetSize.Form)

    /** The detent a sheet moves to on its own. */
    var detent: PresentationDetent? by mutableStateOf(null)

    /** `.interactiveDismissDisabled(_:)` */
    var interactiveDismissDisabled by mutableStateOf(false)

    /** What the system's back does: what the cross of the sheet does, if it has one. */
    internal var requestClose: (() -> Unit)? = null

    /** Whether back leaves the sheet, and not only the page that was opened in it. */
    internal var isLeftByBack: () -> Boolean = { true }

    /** What the status bar covers of the content: nothing in a sheet, its height in a cover. */
    internal var topInset: Dp by mutableStateOf(0.dp)
}

/** What a sheet grows out of and goes back into, see [HlZoomTransition]. */
internal class SheetSource {
    var place: SourcePlace? = null
    val bounds: Rect? get() = place?.bounds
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
 * everything the app shows, and can hold another sheet. `.fullScreenCover` is
 * the same with the size [HLSheetSize.Cover].
 */
@Composable
fun <Item : Any> Sheet(item: Item?, onDismiss: () -> Unit, content: @Composable (Item) -> Unit) {
    // The item outlasts its state until the sheet has slid away.
    var shown by remember { mutableStateOf<Item?>(null) }
    // A form has to know whose time it asks for. Only an account that never had a zone waits here, once and for five seconds at most.
    val isZoneBeingNamed by ProfileTimeZoneBox.shared.isBeingNamed.collectAsState()
    if (item != null && (shown != null || !isZoneBeingNamed)) shown = item
    val current = shown ?: return
    KeepsProfileTimeZone()
    SheetWindow(isClosing = item == null, onClosed = {
        shown = null
        if (item != null) onDismiss()
    }) { content(current) }
}

@OptIn(ExperimentalComposeUiApi::class)
@Composable
private fun SheetWindow(isClosing: Boolean, onClosed: () -> Unit, content: @Composable () -> Unit) {
    val density = LocalDensity.current
    // Read outside the new window, which has no insets of its own before it is laid out.
    val statusBar = with(density) { WindowInsets.statusBars.getTop(this).toDp() }
    val buttons = WindowInsets.tappableElement.asPaddingValues().calculateBottomPadding()
    val scope = rememberCoroutineScope()
    val source = remember { SheetSource() }
    val travel = remember { SheetTravel(catchable = with(density) { 8.dp.toPx() }, source) }
    val whenClosed by rememberUpdatedState(onClosed)
    val slide by rememberUpdatedState(hlAnimation(UnmeasuredMotion.sheet()))
    val slideAway = { speed: Float ->
        scope.launch {
            travel.leave(slide, speed)
            whenClosed()
        }
    }
    // Asked to go it goes. Only a sheet that was thrown down can still be caught.
    val host = remember {
        HLSheetHost(source, dismiss = {
            if (!travel.isLeaving) {
                travel.isLeaving = true
                slideAway(travel.speed)
            }
        })
    }
    val isCover = host.size == HLSheetSize.Cover
    val canBePulled = !isCover && !isClosing && !travel.isLeaving && !travel.isGrowing
    SideEffect { host.topInset = if (isCover) statusBar + NavigationBarMetrics.air(under = statusBar) else 0.dp }
    val goBack = { host.requestClose?.invoke() ?: if (host.interactiveDismissDisabled) Unit else host.dismiss() }
    SteadyDialog(
        onDismissRequest = goBack,
        properties = DialogProperties(dismissOnClickOutside = false, usePlatformDefaultWidth = false, decorFitsSystemWindows = false),
    ) {
        val window = (LocalView.current.parent as? DialogWindowProvider)?.window
        SideEffect {
            // The sheet draws its own shade and its own motion.
            window?.clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
            window?.setWindowAnimations(0)
            window?.setLayout(WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT)
        }
        val reduceMotion = LocalAccessibilityReduceMotion.current
        // Before the content, whose own ways back come first.
        PredictiveBackHandler(!isClosing && !travel.isLeaving) { gesture ->
            val follows = !reduceMotion && !host.interactiveDismissDisabled && host.isLeftByBack()
            try {
                gesture.collect { if (follows) travel.followBack(EaseOut.transform(it.progress), isCover) }
                goBack()
                // It may have asked first, or have closed a page of its own.
                if (follows && !travel.isLeaving) travel.comeBack(scope, slide)
            } catch (cancelled: CancellationException) {
                if (follows) travel.comeBack(scope, slide)
                throw cancelled
            }
        }
        BoxWithConstraints(Modifier.fillMaxSize().semantics { testTagsAsResourceId = true }, contentAlignment = Alignment.TopCenter) {
            val total = with(density) { maxHeight.toPx() }
            val top = if (isCover) 0f else with(density) { statusBar.toPx() }
            val detents = host.size.detents
            travel.lay(detents.associateWith { with(density) { it.top(total.toDp(), top.toDp(), buttons).toPx() } }, total, top)

            LaunchedEffect(isClosing) {
                if (isClosing) {
                    travel.leave(slide, travel.speed)
                    onClosed()
                } else if (source.bounds != null) {
                    travel.grow(slide)
                } else {
                    travel.moveTo(travel.first, slide)
                }
            }
            // A size that changes while the sheet stands (its content was measured, the window turned) moves it there.
            LaunchedEffect(detents, host.detent, total, top) {
                if (travel.isOpen) travel.settle(host.detent?.let(travel::place) ?: travel.nearest(travel.offset), slide)
            }

            Box(
                Modifier
                    .fillMaxSize()
                    .drawBehind { drawRect(Color.Black, alpha = 0.22f * travel.shade) }
                    .clearAndSetSemantics {}
                    .pointerInput(Unit) { detectTapGestures { if (!host.interactiveDismissDisabled) host.dismiss() } },
            )

            val settle = { speed: Float ->
                val target = travel.target(speed, mayClose = !host.interactiveDismissDisabled)
                if (target == travel.closed) slideAway(speed) else scope.launch { travel.moveTo(target, slide, speed) }
                Unit
            }
            Box(
                Modifier
                    .offset { IntOffset(0, (if (isCover) travel.offset.coerceAtLeast(0f) else travel.offset).roundToInt()) }
                    .then(if (isCover) Modifier else Modifier.widthIn(max = HLLayout.readableWidth))
                    .fillMaxWidth()
                    // Read in the layout: while the sheet moves nothing in it is composed again.
                    .layout { measurable, constraints ->
                        // A sheet that is not at its full height floats with a gap around it, as since iOS 26.
                        val gap = if (isCover) 0 else (SheetMetrics.floatingGap.toPx() * travel.floating(top)).roundToInt()
                        // A cover has one height; the end of its spring would measure the page anew.
                        val height = if (isCover) total.roundToInt() else (total - travel.offset.coerceAtMost(travel.lowest)).coerceAtLeast(0f).roundToInt()
                        val sheet = measurable.measure(Constraints.fixed((constraints.maxWidth - 2 * gap).coerceAtLeast(0), (height - gap).coerceAtLeast(0)))
                        layout(constraints.maxWidth, height) { sheet.place(gap, 0) }
                    }
                    // At its full height a sheet runs square into the lower edge of the screen. The lower corners are round only while it floats.
                    .graphicsLayer {
                        clip = true
                        val from = if (travel.grown < 1f) source.bounds else null
                        if (from != null) return@graphicsLayer growsFrom(
                            from, travel.grown, left = (constraints.maxWidth - size.width) / 2, top = travel.offset,
                            corners = if (isCover) 0.dp to 0.dp else SheetMetrics.cornerRadius to SheetMetrics.cornerRadius * travel.floating(top),
                        )
                        scaleX = 1f - UnmeasuredMotion.coverFollowsBack * travel.pulled
                        scaleY = scaleX
                        shape = if (isCover) if (travel.pulled > 0f) RoundedRectangle(SheetMetrics.cornerRadius) else RectangleShape else UnevenRoundedRectangle(SheetMetrics.cornerRadius, SheetMetrics.cornerRadius * travel.floating(top))
                    }
                    .background(HLSurface.primary)
                    .draggable(
                        rememberDraggableState { travel.drag(it, mayClose = !host.interactiveDismissDisabled) },
                        Orientation.Vertical,
                        enabled = canBePulled,
                        // A finger on a sheet in flight stops it before it moves.
                        startDragImmediately = travel.isFlying,
                        onDragStarted = { travel.hold() },
                        onDragStopped = { settle(it) },
                    )
                    .nestedScroll(if (canBePulled) remember(travel) { SheetScroll(travel, settle) { !host.interactiveDismissDisabled } } else NoSheetScroll),
            ) {
                CompositionLocalProvider(
                    LocalHLSheetHost provides host,
                    LocalDismiss provides host.dismiss,
                    LocalHLPushedPageHead provides null,
                    LocalHLSheetBarPlace provides null,
                    // A sheet starts anew: the bars of the page below do not reach into it.
                    LocalSafeAreaInsets provides PaddingValues(top = host.topInset),
                ) {
                    // Glass in the sheet looks through the sheet's own content.
                    HLGlassScope(content)
                }
                if (!isCover) {
                    Box(
                        Modifier
                            .align(Alignment.TopCenter)
                            .padding(top = SheetMetrics.grabberTop)
                            .size(SheetMetrics.grabberWidth, SheetMetrics.grabberHeight)
                            .background(SystemColor.tertiaryLabel, Capsule)
                            .clearAndSetSemantics {},
                    )
                }
            }
        }
    }
}

/** Draws a sheet or a page, which stands at [left] and [top], [grown] of the way from [source] to its own place: as wide as there, and no higher. */
internal fun GraphicsLayerScope.growsFrom(source: Rect, grown: Float, left: Float, top: Float, corners: Pair<Dp, Dp>) {
    val scale = lerp(source.width / size.width, 1f, grown)
    val height = (lerp(source.height, size.height, grown) / scale).coerceAtLeast(1f)
    val round = minOf(source.height / 2, SheetMetrics.cornerRadius.toPx())
    // Round on the way, and in its own shape once it stands.
    val upper = CornerRadius(lerp(round, corners.first.toPx(), grown) / scale)
    val lower = CornerRadius(lerp(round, corners.second.toPx(), grown) / scale)
    transformOrigin = TransformOrigin(0f, 0f)
    scaleX = scale
    scaleY = scale
    translationX = lerp(source.left, left, grown) - left
    translationY = lerp(source.top, top, grown) - top
    // What it grows out of shows through at the very beginning, and again at the end.
    alpha = (grown * 5).coerceIn(0f, 1f)
    shape = object : Shape {
        override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density) =
            Outline.Rounded(RoundRect(Rect(0f, 0f, size.width, height), upper, upper, lower, lower))
    }
}

/** Measures of the sheet the system draws on iOS. At its full height its upper edge is that of the status bar. */
internal object SheetMetrics {
    val grabberTop: Dp = 6.dp
    val grabberWidth: Dp = 60.dp
    val grabberHeight: Dp = 4.dp
    val floatingGap: Dp = 8.dp
    val cornerRadius: Dp = 38.dp
}

/** A height is that of the content: the strip of the three buttons of older Android versions comes on top of it, as on iOS the safe area does. */
private fun PresentationDetent.top(total: Dp, top: Dp, buttons: Dp): Dp = when (this) {
    PresentationDetent.Large -> top
    PresentationDetent.Medium -> maxOf(top, total / 2)
    is PresentationDetent.Height -> maxOf(top, total - height - buttons)
}

/**
 * Where the upper edge of the sheet stands, in pixels from the top of the
 * window. Nearer to its rest than [catchable] it counts as standing: there a
 * tap is meant for what is in the sheet, not for the sheet.
 */
private class SheetTravel(private val catchable: Float, private val source: SheetSource) {
    var offset by mutableFloatStateOf(Float.MAX_VALUE)
        private set
    var closed by mutableFloatStateOf(0f)
        private set
    var isOpen by mutableStateOf(false)
        private set

    /** On its way without a finger, and still far enough from its rest to be caught. */
    var isFlying by mutableStateOf(false)
        private set

    /** Closed by a button, by back or by its content, and not to be stopped. */
    var isLeaving by mutableStateOf(false)

    /** How far the back gesture has gone on a cover, which shrinks under it. */
    var pulled by mutableFloatStateOf(0f)
        private set
    private var rest: Float? = null

    /** Pixels a second of the flight. */
    var speed = 0f
        private set
    private var flight: Job? = null
    private var places by mutableStateOf<Map<PresentationDetent, Float>>(emptyMap())
    private var isLaid = false

    val first: Float get() = places.values.first()
    private val highest: Float get() = places.values.min()
    val lowest: Float get() = places.values.max()

    /** How far the sheet has grown out of what opened it. One that rises from below is grown from the start. */
    var grown by mutableFloatStateOf(1f)
        private set

    /** Not to be pulled meanwhile. */
    var isGrowing by mutableStateOf(false)
        private set

    /** 0 closed, 1 open. */
    val shade: Float get() = if (closed <= highest) 0f else grown.coerceIn(0f, 1f) * ((closed - offset) / (closed - lowest).coerceAtLeast(1f)).coerceIn(0f, 1f)

    fun place(detent: PresentationDetent): Float? = places[detent]

    /** 1 at any lower stop, 0 at [top], the full height. */
    fun floating(top: Float): Float = ((offset - top) / floatingRange).coerceIn(0f, 1f)

    fun lay(places: Map<PresentationDetent, Float>, closed: Float, top: Float) {
        val isSameWindow = this.closed == closed
        if (!isSameWindow) this.closed = closed
        if (this.places != places && !(isSameWindow && isLowerOnlyByWidth(places, top))) this.places = places
        // Not asked of the offset: this runs in the composition, and one that has read it is composed again with every step of the sheet.
        if (!isLaid) offset = closed
        isLaid = true
    }

    /**
     * Up there the height of a sheet decides how wide it is, and the width how
     * many lines its text needs. A sheet as high as its text that is wider now
     * and needs a line less keeps its place: lower it would be narrower again,
     * need the line again, and never come to rest.
     */
    private fun isLowerOnlyByWidth(places: Map<PresentationDetent, Float>, top: Float): Boolean {
        val before = this.places.entries.singleOrNull()?.takeIf { it.key is PresentationDetent.Height } ?: return false
        val after = places.entries.singleOrNull()?.takeIf { it.key is PresentationDetent.Height } ?: return false
        return after.value > before.value && before.value - top < floatingRange
    }

    fun nearest(offset: Float): Float = places.values.minBy { abs(it - offset) }

    /** Moves with the finger and says how much of it was used. Below the lowest stop a sheet that must stay gives only a little. */
    fun drag(delta: Float, mayClose: Boolean): Float {
        hold()
        val before = offset
        val resisted = if (!mayClose && delta > 0 && offset >= lowest) delta * 0.15f else delta
        offset = (offset + resisted).coerceIn(highest, closed)
        return if (offset == before) 0f else delta
    }

    /** The back gesture takes a sheet a part of its way down. */
    fun followBack(progress: Float, isCover: Boolean) {
        if (source.bounds != null) {
            hold()
            grown = 1f - UnmeasuredMotion.sheetFollowsBack * progress
            return
        }
        if (isCover) {
            pulled = progress
            return
        }
        val from = rest ?: nearest(offset).also { rest = it }
        hold()
        offset = from + (closed - from) * UnmeasuredMotion.sheetFollowsBack * progress
    }

    /** Grows out of its source into the place where it is to stand. */
    suspend fun grow(spec: AnimationSpec<Float>) {
        grown = 0f
        offset = first
        isOpen = true
        growTo(1f, spec)
    }

    private suspend fun growTo(share: Float, spec: AnimationSpec<Float>) {
        hold()
        isGrowing = true
        try {
            coroutineScope {
                flight = coroutineContext[Job]
                // The spring is made for pixels, so it runs over the height of the window.
                animate(grown * closed, share * closed, animationSpec = spec) { value, _ -> grown = value / closed }
            }
            grown = share
        } finally {
            isGrowing = false
        }
    }

    /** A new height: a sheet that still grows takes it at once. */
    suspend fun settle(target: Float, spec: AnimationSpec<Float>) {
        if (isGrowing) offset = target else moveTo(target, spec)
    }

    /** Back into its source, where that is still on the screen, else down. A sheet that a finger threw or moved keeps its way. */
    suspend fun leave(spec: AnimationSpec<Float>, speed: Float) {
        if (source.bounds != null && speed == 0f && offset <= lowest) growTo(0f, spec) else moveTo(closed, spec, speed)
    }

    /** Let go of: back to where it stood. */
    fun comeBack(scope: CoroutineScope, spec: AnimationSpec<Float>) {
        val from = rest
        rest = null
        if (from != null) scope.launch { moveTo(from, spec) }
        if (grown < 1f) scope.launch { growTo(1f, spec) }
        if (pulled > 0f) scope.launch { animate(pulled, 0f, animationSpec = tween(200, easing = EaseOut)) { value, _ -> pulled = value } }
    }

    fun target(velocity: Float, mayClose: Boolean): Float {
        // Where the sheet would come to rest, a fifth of a second on.
        val rest = offset + velocity * 0.2f
        val stops = places.values + if (mayClose) listOf(closed) else emptyList()
        return stops.minBy { abs(it - rest) }
    }

    /** Stops it where it is. Whoever let it fly hears of a cancellation. */
    fun hold() {
        flight?.cancel()
        flight = null
        isFlying = false
        speed = 0f
    }

    /** Flies to [target]. A flight that gets a new target keeps its [speed]. */
    suspend fun moveTo(target: Float, spec: AnimationSpec<Float>, speed: Float = this.speed) {
        hold()
        if (offset == target && speed == 0f) {
            isOpen = target != closed
            return
        }
        coroutineScope {
            flight = coroutineContext[Job]
            isOpen = target != closed
            animate(offset, target, speed, spec) { value, now ->
                offset = value
                isFlying = abs(target - value) > catchable
                this@SheetTravel.speed = now
            }
        }
        hold()
    }

    private companion object {
        /** Pixels below the full height over which the gap around a sheet closes. */
        const val floatingRange = 200f
    }
}

/** For a sheet that no finger moves. */
private object NoSheetScroll : NestedScrollConnection

/** A list in the sheet: pulled up it first raises the sheet, pulled down at its start it lowers it. */
private class SheetScroll(
    private val travel: SheetTravel,
    private val settle: (Float) -> Unit,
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
