package dev.healthlog.android.designsystem

object HLZoomTransitionRule {
    fun zooms(reduceMotion: Boolean): Boolean = !reduceMotion
}

// omitted: hlZoomSource, hlZoomTransition, hlActionZoomNamespace, HLActionZoomSource, role: a sheet here is a window of its own,
// omitted: matchedTransitionSource: which cannot grow out of a button in the window below; it rises from the lower edge as with Reduce Motion on iOS
// omitted: isPopover: see hlZoomSource
