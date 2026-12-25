package dev.healthlog.android.screens.dashboard

import dev.healthlog.android.designsystem.HLMotion

object DashboardParallaxMath {
    /** The greeting fades to its floor over the first points of scrolling. With animations turned off it stays. */
    fun greetingOpacity(scrollOffset: Float, reduceMotion: Boolean): Float {
        if (reduceMotion) return 1f
        val progress = (maxOf(0f, scrollOffset) / HLMotion.parallaxFadeDistance).coerceAtMost(1f)
        return 1f - (1f - HLMotion.parallaxFadeFloor) * progress
    }
}
// omitted: DashboardParallaxModel: the scroll state of the page is read while drawing
// omitted: DashboardMatchedGeometryID, matchedTileGeometry: a tile opens on another tab, so nothing flies between the two
// inlined: value: read from the scroll state while drawing
