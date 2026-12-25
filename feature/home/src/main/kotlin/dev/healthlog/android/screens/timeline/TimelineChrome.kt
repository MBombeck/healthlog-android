package dev.healthlog.android.screens.timeline

import android.accessibilityservice.AccessibilityServiceInfo
import android.content.Context
import android.view.accessibility.AccessibilityManager
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.changedToDown
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import dev.healthlog.android.designsystem.OnChange
import dev.healthlog.android.stores.TimelineStore
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.delay

/**
 * When the controls of the timeline step aside for the board, and when they come
 * back. Held across, and in the full chart at every height, they fade after a
 * few quiet seconds; any touch brings them back, like in a photo viewer.
 *
 * Nothing hides while a finger rests on the page, nor ever when somebody needs
 * TalkBack or switches or a text size of the accessibility settings. A touch on
 * the bar itself keeps the bar until the next touch on the page: a menu that
 * hangs from it stays open as long as it likes.
 */
data class TimelineChromeState(
    val isHidden: Boolean = false,
    /** Counts every new beginning of the rest; a timer only hides for its own. */
    val generation: Int = 0,
    val holds: Set<Hold> = emptySet(),
) {
    /** What keeps the controls on the screen. */
    enum class Hold {
        /** A finger on the page. */
        touch,

        /** The last touch was on the bar. */
        bar,
    }

    /** The controls come back and the rest begins anew. */
    fun interact(): TimelineChromeState = copy(isHidden = false, generation = generation + 1)

    fun hold(hold: Hold): TimelineChromeState = copy(holds = holds + hold).interact()

    /** The rest begins from now. */
    fun release(hold: Hold): TimelineChromeState = if (hold in holds) copy(holds = holds - hold, generation = generation + 1) else this

    fun touchBegan(onPage: Boolean): TimelineChromeState = if (onPage) copy(holds = holds - Hold.bar).hold(Hold.touch) else hold(Hold.bar)

    fun touchesEnded(): TimelineChromeState = release(Hold.touch)

    /** Hides if nothing moved since and nothing holds the controls. */
    fun restEnded(generation: Int, autoHides: Boolean): TimelineChromeState =
        if (autoHides && holds.isEmpty() && generation == this.generation) copy(isHidden = true) else this

    /** The page stopped hiding (turned upright, TalkBack came on): show. */
    fun autoHidesChanged(autoHides: Boolean): TimelineChromeState = copy(isHidden = isHidden && autoHides, generation = generation + 1)

    companion object {
        /** How long the page rests before the controls fade. */
        val restDuration: Duration = 3.5.seconds

        /** Whether the controls hide at all on the page: only in a low window. Upright every scroll would bring the bar back and it would flicker. */
        fun autoHides(density: TimelineDensity, showsBoard: Boolean, assistiveTechnology: Boolean, accessibilityTextSize: Boolean): Boolean =
            density == TimelineDensity.short && autoHidesFullChart(showsBoard, assistiveTechnology, accessibilityTextSize)

        /** The full chart is all there is and nothing scrolls under a bar, so there they hide at every height. */
        fun autoHidesFullChart(showsBoard: Boolean, assistiveTechnology: Boolean, accessibilityTextSize: Boolean): Boolean =
            showsBoard && !assistiveTechnology && !accessibilityTextSize

        /** Below the bar. */
        fun isOnPage(point: Offset, barBottom: Float): Boolean = point.y >= barBottom

        /** Not on one of the controls that float over the page. */
        fun isOnPage(point: Offset, floatingControls: Collection<Rect>): Boolean = floatingControls.none { it.contains(point) }
    }
}

/**
 * Every finger that comes down, on the bar too, and the last one that lifts. It
 * takes part in no gesture, so taps, drags and pinches of the board run as before.
 */
fun Modifier.timelineTouches(chrome: MutableState<TimelineChromeState>, isOnPage: (Offset) -> Boolean): Modifier = pointerInput(chrome) {
    awaitEachGesture {
        do {
            val event = awaitPointerEvent(PointerEventPass.Initial)
            event.changes.filter { it.changedToDown() }.forEach { chrome.value = chrome.value.touchBegan(onPage = isOnPage(it.position)) }
        } while (event.changes.any { it.pressed })
        chrome.value = chrome.value.touchesEnded()
    }
}

/** `.timelineChrome(_:autoHides:store:)`: the timer behind it, and what else brings the controls back. */
@Composable
fun TimelineChrome(chrome: MutableState<TimelineChromeState>, autoHides: Boolean, store: TimelineStore?) {
    // A choice from the menu, a pinch: the page changed.
    OnChange(store?.period) { _, _ -> chrome.value = chrome.value.interact() }
    OnChange(store?.window) { _, _ -> chrome.value = chrome.value.interact() }
    LaunchedEffect(autoHides) { chrome.value = chrome.value.autoHidesChanged(autoHides) }
    val hides by rememberUpdatedState(autoHides)
    LaunchedEffect(chrome.value.generation, autoHides) {
        if (!autoHides) return@LaunchedEffect
        val generation = chrome.value.generation
        delay(TimelineChromeState.restDuration)
        chrome.value = chrome.value.restEnded(generation, autoHides = hides)
    }
}

/** `accessibilityVoiceOverEnabled || accessibilitySwitchControlEnabled`: TalkBack, or a service that drives the phone by keys and switches. */
@Composable
fun rememberAssistiveTechnology(): Boolean {
    val manager = LocalContext.current.getSystemService(Context.ACCESSIBILITY_SERVICE) as AccessibilityManager
    var isOn by remember { mutableStateOf(manager.isAssistive()) }
    DisposableEffect(manager) {
        val state = AccessibilityManager.AccessibilityStateChangeListener { isOn = manager.isAssistive() }
        val touch = AccessibilityManager.TouchExplorationStateChangeListener { isOn = manager.isAssistive() }
        manager.addAccessibilityStateChangeListener(state)
        manager.addTouchExplorationStateChangeListener(touch)
        onDispose {
            manager.removeAccessibilityStateChangeListener(state)
            manager.removeTouchExplorationStateChangeListener(touch)
        }
    }
    return isOn
}

private fun AccessibilityManager.isAssistive(): Boolean = isTouchExplorationEnabled ||
    isEnabled && getEnabledAccessibilityServiceList(AccessibilityServiceInfo.FEEDBACK_ALL_MASK).any { it.flags and AccessibilityServiceInfo.FLAG_REQUEST_FILTER_KEY_EVENTS != 0 }

// omitted: scroll: a finger that scrolls rests on the page, and what glides on afterwards ends within the rest
// omitted: pointerMoved, pointerRestartInterval, lastPointerRestart: the pointer of an iPad
// omitted: TimelineKeyPresses, observe, install: a keyboard; the arrow keys and Tab move the focus here, and the controls stay with a switch device
// omitted: TimelineWindowTouches, TimelineTouchRecognizer, AnchorView, makeUIView, updateUIView, dismantleUIView, didMoveToWindow, recognizer, gestureRecognizer, touchesBegan, touchesCancelled, reset, onTouch: recognisers of UIKit, timelineTouches sees the same fingers
// inlined: timelineChrome, persistentSystemOverlays, toolbarVisibility: TimelineChrome, timelineTouches and `showsBar` of the sheet
// inlined: easeInOut 0.35: the fade of TimelineFullChart
