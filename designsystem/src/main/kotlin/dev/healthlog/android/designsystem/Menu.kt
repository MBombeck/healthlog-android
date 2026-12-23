package dev.healthlog.android.designsystem

import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventTimeoutCancellationException
import androidx.compose.ui.input.pointer.changedToUp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.window.PopupProperties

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
        val action: () -> Unit,
    ) : Item

    internal data object Separator : Item
    internal data class Header(val title: String) : Item

    internal val items = mutableListOf<Item>()

    /** [isSelected] is for an entry of a choice: the chosen one carries the check. */
    fun Button(
        title: String,
        systemImage: String? = null,
        role: ButtonRole? = null,
        isSelected: Boolean? = null,
        enabled: Boolean = true,
        identifier: String? = null,
        action: () -> Unit,
    ) {
        items += Entry(title, systemImage, role, isSelected, enabled, identifier, action)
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
        Button({ isPresented = true }, modifier, enabled, style, label)
        MenuPopup(isPresented, { isPresented = false }, content)
    }
}

/** Says to the menu around it that the finger rests on something with a menu of its own. */
private class ContextMenuGate {
    var isTakenInside = false
}

private val LocalContextMenuGate = staticCompositionLocalOf<ContextMenuGate?> { null }

/**
 * `.contextMenu { }`: a long press on [content] opens the menu. Its entries are
 * also actions of the element for a screen reader, as iOS offers them. Of two
 * menus around the finger the inner one opens. Not [isEnabled], it is as if
 * there were none.
 */
@Composable
fun ContextMenu(menu: MenuContent.() -> Unit, modifier: Modifier = Modifier, isEnabled: Boolean = true, content: @Composable () -> Unit) {
    var isPresented by remember { mutableStateOf(false) }
    val haptics = LocalHapticFeedback.current
    val open by rememberUpdatedState {
        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
        isPresented = true
    }
    val entries = MenuContent().apply(menu).items.filterIsInstance<MenuContent.Entry>()
    val outer = LocalContextMenuGate.current
    val gate = remember { ContextMenuGate() }
    Box(
        modifier
            .semantics {
                customActions = entries.filter { it.enabled }.map { entry ->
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
        MenuPopup(isPresented, { isPresented = false }, menu)
    }
}

@Composable
internal fun MenuPopup(isPresented: Boolean, onDismiss: () -> Unit, content: MenuContent.() -> Unit) {
    if (!isPresented) return
    val gap = with(LocalDensity.current) { 6.dp.roundToPx() }
    val margin = with(LocalDensity.current) { PopupShadowRoom.roundToPx() }
    val position = remember(gap, margin) { MenuPosition(gap, margin) }
    Popup(position, onDismissRequest = onDismiss, properties = PopupProperties(focusable = true, clippingEnabled = false)) {
        val shown = remember { Animatable(0f) }
        val spec = hlAnimation(UnmeasuredMotion.menu())
        LaunchedEffect(Unit) { shown.animateTo(1f, spec) }
        val shape = RoundedRectangle(HLRadius.xxl)
        Column(
            Modifier
                .closesBeside(onDismiss)
                .graphicsLayer {
                    alpha = shown.value.coerceIn(0f, 1f)
                    val scale = 0.7f + 0.3f * shown.value
                    scaleX = scale
                    scaleY = scale
                    transformOrigin = TransformOrigin(position.originX, position.originY)
                }
                .padding(PopupShadowRoom)
                .hlShadow(ShadowToken(Color.Black.opacity(0.18), radius = 20.dp, x = 0.dp, y = 8.dp), shape)
                .clip(shape)
                .background(HLColor.surfaceElevated)
                .strokeBorder(HLColor.separator.opacity(0.6), 0.5.dp, shape)
                .closesBeside {}
                .width(250.dp)
                .heightIn(max = 480.dp)
                .verticalScroll(rememberScrollState())
                .padding(vertical = HLSpace.sm),
        ) {
            val items = MenuContent().apply(content).items
            val hasLeading = items.any { it is MenuContent.Entry && (it.systemImage != null || it.isSelected != null) }
            for (item in items) {
                when (item) {
                    is MenuContent.Entry -> MenuRow(item, hasLeading) {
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
            Text(entry.title, Modifier.weight(1f), Font.hlBody, color)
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

    override fun calculatePosition(anchorBounds: IntRect, windowSize: IntSize, layoutDirection: LayoutDirection, popupContentSize: IntSize): IntOffset {
        // The room for the shadow may reach past the window, the menu itself keeps a small distance from it.
        val reach = margin - gap
        val x = (anchorBounds.center.x - popupContentSize.width / 2).coerceIn(-reach, maxOf(-reach, windowSize.width - popupContentSize.width + reach))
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
