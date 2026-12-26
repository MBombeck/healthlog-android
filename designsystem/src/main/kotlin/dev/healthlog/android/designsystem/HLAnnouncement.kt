package dev.healthlog.android.designsystem

import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics

/**
 * `.hlAnnounces(_:urgent:)`: says [text] when the element turns up and again
 * when the words change, although TalkBack rests elsewhere. Null says nothing.
 * iOS posts an announcement; Android reads a live region by itself.
 *
 * @param urgent for a failure or a line with a deadline: it is said before what TalkBack is about to read
 */
fun Modifier.hlAnnounces(text: String?, urgent: Boolean = false): Modifier = if (text.isNullOrEmpty()) this else semantics(mergeDescendants = true) {
    contentDescription = text
    liveRegion = if (urgent) LiveRegionMode.Assertive else LiveRegionMode.Polite
}

// omitted: HLAnnouncement.post, isVoiceOverRunning: a live region speaks by itself, and only while a screen reader runs
