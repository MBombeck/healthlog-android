package dev.healthlog.android.testing.capture

import androidx.compose.runtime.Composer
import androidx.compose.runtime.CompositionTracer
import androidx.compose.runtime.InternalComposeTracingApi
import androidx.compose.ui.test.MainTestClock

/**
 * Counts in how many frames each composable of this app runs, by the name and
 * line the compiler gives it: `designsystem.HLCard (HLCard.kt:92)`. A list that
 * composes its thirty rows once has run in one frame.
 *
 * A motion is quiet when its frames only draw: what moves is read in the layout
 * or in the drawing, never in the composition. A composable that runs once for
 * every frame of it makes a phone stutter long before a test sees it.
 */
@OptIn(InternalComposeTracingApi::class)
class RecompositionCounter : CompositionTracer {
    private val frames = sortedMapOf<String, MutableSet<Long>>()
    private var now: () -> Long = { 0 }

    override fun traceEventStart(key: Int, dirty1: Int, dirty2: Int, info: String) {
        if (info.startsWith(OURS)) frames.getOrPut(info.removePrefix(OURS)) { mutableSetOf() } += now()
    }

    override fun traceEventEnd() = Unit

    override fun isTraceInProgress(): Boolean = true

    /** What ran while [block] did, and in how many frames of [clock]. Everything here is on the main thread, so nothing is missed. */
    fun during(clock: MainTestClock, block: () -> Unit): Map<String, Int> {
        frames.clear()
        now = { clock.currentTime }
        Composer.setTracer(this)
        try {
            block()
        } finally {
            Composer.setTracer(null)
        }
        return frames.mapValues { it.value.size }
    }

    private companion object {
        const val OURS = "dev.healthlog.android."
    }
}
