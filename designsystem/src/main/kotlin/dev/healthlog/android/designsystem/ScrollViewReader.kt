package dev.healthlog.android.designsystem

import androidx.compose.animation.core.AnimationSpec
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot

/** `ScrollViewReader`: scrolls an [HLPage] to what carries [Modifier.scrollAnchor]. The page fills the screen from the top. */
class ScrollViewProxy(val scrollState: ScrollState) {
    enum class Anchor { top, center }

    internal val places = mutableMapOf<String, LayoutCoordinates>()

    /** Nothing happens for an id that is not on the page. [topInset] is what the bar covers, in pixels. */
    suspend fun scrollTo(id: String, anchor: Anchor, topInset: Float, animation: AnimationSpec<Float>) {
        // The first layout has to stand before anything has a place.
        withFrameNanos {}
        val place = places[id]?.takeIf { it.isAttached } ?: return
        val top = place.positionInRoot().y
        val distance = when (anchor) {
            Anchor.top -> top - topInset
            Anchor.center -> top + place.size.height / 2f - scrollState.viewportSize / 2f
        }
        scrollState.animateScrollBy(distance, animation)
    }
}

/** `.id(_:)` of something a [ScrollViewProxy] goes to. */
fun Modifier.scrollAnchor(proxy: ScrollViewProxy, id: String): Modifier = onGloballyPositioned { proxy.places[id] = it }
