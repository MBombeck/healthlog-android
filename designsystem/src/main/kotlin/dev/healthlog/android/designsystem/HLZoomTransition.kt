package dev.healthlog.android.designsystem

import android.os.SystemClock
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onPlaced

object HLZoomTransitionRule {
    fun zooms(reduceMotion: Boolean): Boolean = !reduceMotion

    /** The card of a chart, for the chart on the whole screen. */
    const val chart = "chart"

    /** A tile, for the page it leads to on another tab. */
    const val tile = "tile"

    /** How long after the touch a sheet still counts as opened by it. */
    internal const val answersWithin = 1_000L
}

/** Where something stands. No state: it is asked while a sheet moves. */
internal class SourcePlace {
    var coordinates: LayoutCoordinates? = null

    /** Where it is now. `null` when it is no longer on the screen. */
    val bounds: Rect? get() = coordinates?.takeIf { it.isAttached }?.boundsInWindow()?.takeIf { it.width >= 1f && it.height >= 1f }
}

/** What was touched last, so a sheet in a window of its own can find the place it was opened from. */
internal object TouchedSource {
    private var id: Any? = null
    private var place: SourcePlace? = null
    private var time = 0L

    fun touched(id: Any, place: SourcePlace) {
        this.id = id
        this.place = place
        time = SystemClock.uptimeMillis()
    }

    /** Once: the next sheet may open from somewhere else, or from a link. */
    fun take(id: Any): SourcePlace? {
        val found = place.takeIf { this.id == id && SystemClock.uptimeMillis() - time < HLZoomTransitionRule.answersWithin }
        this.id = null
        place = null
        return found
    }
}

/** `.hlZoomSource(_:in:)`: the place a sheet grows out of. */
fun Modifier.hlZoomSource(id: Any): Modifier = composed {
    val place = remember { SourcePlace() }
    onPlaced { place.coordinates = it }.pointerInput(id) {
        awaitEachGesture {
            awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            do {
                val event = awaitPointerEvent(PointerEventPass.Initial)
                // A long press and a scroll do not open it, so the time counts from the end.
                if (event.changes.none { it.pressed }) TouchedSource.touched(id, place)
            } while (event.changes.any { it.pressed })
        }
    }
}

/** `.hlZoomTransition(from:in:)`, said by the content of a sheet: it grows out of what is marked with the same [id], and goes back there. */
@Composable
fun HlZoomTransition(id: Any) {
    val host = LocalHLSheetHost.current ?: return
    val zooms = HLZoomTransitionRule.zooms(LocalAccessibilityReduceMotion.current)
    remember(host) { (if (zooms) TouchedSource.take(id) else null).also { host.source.place = it } }
}

// inlined: hlActionZoomNamespace, HLActionZoomSource, role: the actions of a header are marked with their role
// omitted: isPopover: nothing opens as a popover in one column
