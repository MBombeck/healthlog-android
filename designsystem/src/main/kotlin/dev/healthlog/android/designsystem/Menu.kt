package dev.healthlog.android.designsystem

import android.os.Build
import android.view.WindowManager
import androidx.activity.compose.PredictiveBackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventTimeoutCancellationException
import androidx.compose.ui.input.pointer.changedToUp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.window.PopupProperties
import kotlin.math.roundToInt
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

/** `ButtonRole` */
enum class ButtonRole { destructive, cancel }

/** What stands in a menu, in the words of SwiftUI: `Button`, `Divider`, `Section`. */
class MenuContent {
    internal sealed interface Item
    internal data class Entry(
        val title: String,
        val systemImage: String?,
        val role: ButtonRole?,
        val isSelected: Boolean?,
        val enabled: Boolean,
        val identifier: String?,
        val subtitle: String?,
        val action: () -> Unit,
    ) : Item

    internal data object Separator : Item
    internal data class Header(val title: String) : Item

    internal val items = mutableListOf<Item>()

    /** [isSelected] is for an entry of a choice: the chosen one carries the check. [subtitle] is a second text in its label, a quieter line under the title. */
    fun Button(
        title: String,
        systemImage: String? = null,
        role: ButtonRole? = null,
        isSelected: Boolean? = null,
        enabled: Boolean = true,
        identifier: String? = null,
        subtitle: String? = null,
        action: () -> Unit,
    ) {
        items += Entry(title, systemImage, role, isSelected, enabled, identifier, subtitle, action)
    }

    fun Divider() {
        items += Separator
    }

    /** A group with a divider around it, and a small title if it has one. */
    fun Section(title: String? = null, content: MenuContent.() -> Unit) {
        if (items.isNotEmpty()) Divider()
        if (title != null) items += Header(title)
        content()
    }
}

/** `Menu { } label: { }`: a tap on [label] opens the menu at it. */
@Composable
fun Menu(content: MenuContent.() -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true, style: ButtonStyle = PlainButtonStyle, label: @Composable () -> Unit) {
    var isPresented by remember { mutableStateOf(false) }
    Box(propagateMinConstraints = true) {
        Button({ isPresented = true }, modifier, enabled, style, label = label)
        MenuPopup(isPresented, { isPresented = false }, content)
    }
}

/** Says to the menu around it that the finger rests on something with a menu of its own. */
private class ContextMenuGate {
    var isTakenInside = false
}

private val LocalContextMenuGate = staticCompositionLocalOf<ContextMenuGate?> { null }

/** Where something stands in the window. No state: it is only read when the menu opens. */
private class Place {
    var position = Offset.Zero
    var size = IntSize.Zero
}

/**
 * `.contextMenu { }`: a long press on [content] lifts it out of the page and
 * hangs the menu on it. Its entries are
 * also actions of the element for a screen reader, as iOS offers them. Of two
 * menus around the finger the inner one opens. Not [isEnabled], it is as if
 * there were none.
 */
@Composable
fun ContextMenu(menu: MenuContent.() -> Unit, modifier: Modifier = Modifier, isEnabled: Boolean = true, content: @Composable () -> Unit) =
    ContextMenu(speaksEntries = true, menu, modifier, isEnabled, content)

/** @param speaksEntries `false` where the content already offers the entries to a screen reader itself */
@Composable
internal fun ContextMenu(speaksEntries: Boolean, menu: MenuContent.() -> Unit, modifier: Modifier = Modifier, isEnabled: Boolean = true, content: @Composable () -> Unit) {
    var isPresented by remember { mutableStateOf(false) }
    val haptics = LocalHapticFeedback.current
    val open by rememberUpdatedState {
        haptics.performHapticFeedback(HLHaptic.lift)
        isPresented = true
    }
    val entries = MenuContent().apply(menu).items.filterIsInstance<MenuContent.Entry>()
    val outer = LocalContextMenuGate.current
    val gate = remember { ContextMenuGate() }
    val place = remember { Place() }
    Box(
        modifier
            .onGloballyPositioned {
                place.position = it.positionInWindow()
                place.size = it.size
            }
            .semantics {
                if (speaksEntries) customActions = entries.filter { it.enabled }.map { entry ->
                    CustomAccessibilityAction(entry.title) {
                        entry.action()
                        true
                    }
                }
            }
            .pointerInput(outer, isEnabled) {
                if (!isEnabled) return@pointerInput
                awaitEachGesture {
                    // Before the content sees it, so a button below does not also act when the finger lifts.
                    awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                    // This pass goes from the outside in: a menu further in answers right after.
                    gate.isTakenInside = false
                    outer?.isTakenInside = true
                    try {
                        withTimeout(viewConfiguration.longPressTimeoutMillis) { waitForUpOrCancellation(PointerEventPass.Initial) }
                    } catch (_: PointerEventTimeoutCancellationException) {
                        if (gate.isTakenInside) return@awaitEachGesture
                        open()
                        do {
                            val event = awaitPointerEvent(PointerEventPass.Initial)
                            val lifted = event.changes.all { it.changedToUp() }
                            event.changes.forEach { it.consume() }
                        } while (!lifted)
                    }
                }
            },
        propagateMinConstraints = true,
    ) {
        CompositionLocalProvider(LocalContextMenuGate provides gate, content)
        LiftedMenu(isPresented, place, { isPresented = false }, menu, content)
    }
}

/**
 * From 0 to 1 as a menu opens, and back before it is gone. `null` while there
 * is none.
 */
@Composable
private fun menuShown(isPresented: Boolean): Animatable<Float, AnimationVector1D>? {
    val shown = remember { Animatable(0f) }
    var isThere by remember { mutableStateOf(false) }
    val opens = hlAnimation(UnmeasuredMotion.menu())
    val goes = hlAnimation(UnmeasuredMotion.menuGoes())
    LaunchedEffect(isPresented) {
        if (isPresented) isThere = true
        shown.animateTo(if (isPresented) 1f else 0f, if (isPresented) opens else goes)
        isThere = isPresented
    }
    return if (isPresented || isThere) shown else null
}

/** The back gesture takes the menu along: let go, it closes from there, or comes back. */
@Composable
private fun GoesWithBackGesture(shown: Animatable<Float, AnimationVector1D>, isPresented: Boolean, onDismiss: () -> Unit) {
    val reduceMotion = LocalAccessibilityReduceMotion.current
    val scope = rememberCoroutineScope()
    PredictiveBackHandler(isPresented) { gesture ->
        try {
            gesture.collect { if (!reduceMotion) shown.snapTo(1f - UnmeasuredMotion.menuFollowsBack * it.progress) }
            onDismiss()
        } catch (cancelled: CancellationException) {
            scope.launch { shown.animateTo(1f, UnmeasuredMotion.menuGoes()) }
            throw cancelled
        }
    }
}

/**
 * What a long press shows on the phone: the page steps back behind a shade (and
 * a blur, where the device has one between windows), what was pressed stays
 * bright in its place, and the menu hangs on it. Without room below, it moves up
 * first, so the two never lie on a neighbour that could be taken for the owner.
 */
@Composable
private fun LiftedMenu(isPresented: Boolean, place: Place, onDismiss: () -> Unit, menu: MenuContent.() -> Unit, content: @Composable () -> Unit) {
    val shown = menuShown(isPresented) ?: return
    val density = LocalDensity.current
    val above = with(density) { WindowInsets.statusBars.getTop(this) }
    val below = with(density) { WindowInsets.navigationBars.getBottom(this) }
    SteadyDialog(onDismiss, DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        val window = (LocalView.current.parent as? DialogWindowProvider)?.window
        GoesWithBackGesture(shown, isPresented, onDismiss)
        SideEffect {
            // What goes no longer takes a touch, the page below has it again.
            window?.setFlags(if (isPresented) 0 else WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE, WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE)
            window?.clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
            window?.setWindowAnimations(0)
            window?.setLayout(WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                window?.addFlags(WindowManager.LayoutParams.FLAG_BLUR_BEHIND)
                window?.attributes = window.attributes.apply { blurBehindRadius = with(density) { UnmeasuredMotion.contextBlur.roundToPx() } }
            }
        }
        Layout(
            content = {
                Box(
                    Modifier
                        .drawBehind { drawRect(Color.Black, alpha = UnmeasuredMotion.contextShade * shown.value.coerceIn(0f, 1f)) }
                        .clearAndSetSemantics {}
                        .pointerInput(Unit) { detectTapGestures { onDismiss() } },
                )
                Box(
                    Modifier
                        .graphicsLayer {
                            scaleX = 1f + (UnmeasuredMotion.contextLift - 1f) * shown.value
                            scaleY = scaleX
                        }
                        .clearAndSetSemantics {},
                    propagateMinConstraints = true,
                ) { content() }
                MenuCard(menu, isPresented, onDismiss, shown) { TransformOrigin(0.15f, 0.1f) }
            },
            Modifier.fillMaxSize(),
        ) { (shade, card, hanging), constraints ->
            val gap = 8.dp.roundToPx()
            val room = PopupShadowRoom.roundToPx()
            val width = constraints.maxWidth
            val height = constraints.maxHeight
            val page = shade.measure(Constraints.fixed(width, height))
            val lifted = card.measure(Constraints.fixed(place.size.width, place.size.height))
            val list = hanging.measure(Constraints(maxWidth = width + room * 2, maxHeight = height - above - below + room * 2))
            val listWidth = list.width - room * 2
            val listHeight = list.height - room * 2
            val from = place.position.y.roundToInt()
            val lowest = height - below - gap - listHeight
            val missing = (from + lifted.height + gap - lowest).coerceAtLeast(0)
            val to = maxOf(minOf(from, above + gap), from - missing)
            val listTop = minOf(to + lifted.height + gap, lowest).coerceAtLeast(above)
            val left = place.position.x.roundToInt()
            val listLeft = left.coerceIn(gap, maxOf(gap, width - gap - listWidth))
            layout(width, height) {
                page.place(0, 0)
                lifted.place(left, from + ((to - from) * shown.value.coerceIn(0f, 1f)).roundToInt())
                list.place(listLeft - room, listTop - room)
            }
        }
    }
}

@Composable
internal fun MenuPopup(isPresented: Boolean, onDismiss: () -> Unit, content: MenuContent.() -> Unit) {
    val shown = menuShown(isPresented) ?: return
    val gap = with(LocalDensity.current) { 6.dp.roundToPx() }
    val margin = with(LocalDensity.current) { PopupShadowRoom.roundToPx() }
    val position = remember(gap, margin) { MenuPosition(gap, margin) }
    Popup(position, onDismissRequest = onDismiss, properties = PopupProperties(focusable = isPresented, clippingEnabled = false)) {
        MenuCard(content, isPresented, onDismiss, shown, beside = { position.beside = it }) { TransformOrigin(position.originX, position.originY) }
    }
}

/** Between a menu and the edge of the window. */
private val MenuEdge: Dp = 8.dp

/**
 * [PopupShadowRoom] around the card. A card that needs more of the window's width takes it from the room beside it, and
 * [beside] hears how much is left there.
 */
private fun Modifier.shadowRoom(windowWidth: Int, beside: (Int) -> Unit): Modifier = layout { measurable, constraints ->
    val room = PopupShadowRoom.roundToPx()
    val edge = MenuEdge.roundToPx()
    val widest = minOf(constraints.maxWidth, windowWidth) - edge * 2
    val card = measurable.measure(Constraints(maxWidth = widest.coerceAtLeast(0), maxHeight = (constraints.maxHeight - room * 2).coerceAtLeast(0)))
    val side = ((constraints.maxWidth - card.width) / 2).coerceIn(edge, room)
    beside(side)
    layout(card.width + side * 2, card.height + room * 2) { card.place(side, room) }
}

/**
 * The rows of a menu on the surface of glass. [origin] is where it grows from. It is as wide as on iOS, and wider only
 * for a word that would break at a large text size.
 */
@Composable
private fun MenuCard(
    content: MenuContent.() -> Unit, isPresented: Boolean, onDismiss: () -> Unit, shown: Animatable<Float, AnimationVector1D>, beside: (Int) -> Unit = {}, origin: () -> TransformOrigin,
) {
    val shape = RoundedRectangle(HLRadius.xxl)
    val windowWidth = LocalWindowInfo.current.containerSize.width
    // Only then: a text that was asked for its narrowest width gets extra room above and below Korean letters.
    val isLargeText = LocalDensity.current.fontScale > 1f
    Column(
        Modifier
            .closesBeside(onDismiss)
            // Closed, it is only a picture of itself.
            .then(if (isPresented) Modifier else Modifier.clearAndSetSemantics {})
            .graphicsLayer {
                alpha = shown.value.coerceIn(0f, 1f)
                val scale = 0.7f + 0.3f * shown.value
                scaleX = scale
                scaleY = scale
                transformOrigin = origin()
            }
            .shadowRoom(windowWidth, beside)
            .hlShadow(ShadowToken(Color.Black.opacity(0.18), radius = 20.dp, x = 0.dp, y = 8.dp), shape)
            .clip(shape)
            .background(hlGlassSolid)
            .strokeBorder(HLColor.separator.opacity(0.6), 0.5.dp, shape)
            .closesBeside {}
            .then(if (isLargeText) Modifier.widthIn(min = 250.dp).width(IntrinsicSize.Min) else Modifier.width(250.dp))
            .heightIn(max = 480.dp)
            .verticalScroll(rememberScrollState())
            .padding(vertical = HLSpace.sm),
    ) {
        val items = MenuContent().apply(content).items
        val hasLeading = items.any { it is MenuContent.Entry && (it.systemImage != null || it.isSelected != null) }
        for (item in items) {
            when (item) {
                is MenuContent.Entry -> MenuRow(item, hasLeading) {
                    if (!isPresented) return@MenuRow
                    onDismiss()
                    item.action()
                }
                MenuContent.Separator -> Divider(Modifier.padding(horizontal = HLSpace.lg, vertical = HLSpace.xs))
                is MenuContent.Header -> Text(
                    item.title,
                    Modifier.padding(horizontal = HLSpace.lg, vertical = HLSpace.xs).semantics { heading() },
                    Font.hlFootnote.weight(Font.Weight.semibold),
                    SystemColor.secondaryLabel,
                )
            }
        }
    }
}

@Composable
private fun MenuRow(entry: MenuContent.Entry, hasLeading: Boolean, action: () -> Unit) {
    val ink = if (entry.role == ButtonRole.destructive) SystemColor.systemRed else SystemColor.label
    val tagged = if (entry.identifier != null) Modifier.testTag(entry.identifier) else Modifier
    Button(
        action,
        tagged.semantics { if (entry.isSelected != null) selected = entry.isSelected },
        entry.enabled,
    ) {
        Row(
            Modifier.fillMaxWidth().heightIn(min = 44.dp).padding(horizontal = HLSpace.lg, vertical = HLSpace.sm),
            horizontalArrangement = Arrangement.spacedBy(HLSpace.md),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            val color = if (entry.enabled) ink else ink.opacity(0.35)
            if (hasLeading) {
                Box(Modifier.width(24.dp), contentAlignment = Alignment.Center) {
                    val symbol = if (entry.isSelected == true) "checkmark" else entry.systemImage
                    if (symbol != null) Image(symbol, font = Font.hlBody, foregroundStyle = color)
                }
            }
            Column(Modifier.weight(1f)) {
                Text(entry.title, font = Font.hlBody, foregroundStyle = color)
                if (entry.subtitle != null) Text(entry.subtitle, font = Font.hlSubhead, foregroundStyle = SystemColor.secondaryLabel)
            }
        }
    }
}

/** Clear room around a card that opens over the page, so the window it stands in does not cut its shadow off. */
internal val PopupShadowRoom: Dp = 40.dp

/** A tap in that room is a tap beside the card; on the card itself it does nothing. */
internal fun Modifier.closesBeside(onDismiss: () -> Unit): Modifier = pointerInput(Unit) { detectTapGestures { onDismiss() } }

/** Under the control it belongs to, above it where there is no room below, over it where neither is enough. Always inside the window. */
private class MenuPosition(private val gap: Int, private val margin: Int) : PopupPositionProvider {
    var originX = 0.5f
        private set
    var originY = 0f
        private set

    /** The room left and right of the card, less than [margin] around a wide one. */
    var beside = margin

    override fun calculatePosition(anchorBounds: IntRect, windowSize: IntSize, layoutDirection: LayoutDirection, popupContentSize: IntSize): IntOffset {
        // The room for the shadow may reach past the window, the menu itself keeps a small distance from it.
        val reach = margin - gap
        val reachBeside = (beside - gap).coerceAtLeast(0)
        val x = (anchorBounds.center.x - popupContentSize.width / 2).coerceIn(-reachBeside, maxOf(-reachBeside, windowSize.width - popupContentSize.width + reachBeside))
        val below = anchorBounds.bottom + gap - margin
        val above = anchorBounds.top - gap + margin - popupContentSize.height
        val lowest = windowSize.height + reach - popupContentSize.height
        val y = when {
            below <= lowest -> below
            above + reach >= 0 -> above
            else -> maxOf(-reach, lowest)
        }
        originX = ((anchorBounds.center.x - x) / popupContentSize.width.toFloat().coerceAtLeast(1f)).coerceIn(0f, 1f)
        originY = ((anchorBounds.center.y - y) / popupContentSize.height.toFloat().coerceAtLeast(1f)).coerceIn(0f, 1f)
        return IntOffset(x, y)
    }
}
