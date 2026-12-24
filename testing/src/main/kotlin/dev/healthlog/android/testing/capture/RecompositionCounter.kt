package dev.healthlog.android.testing.capture

import androidx.compose.runtime.Composer
import androidx.compose.runtime.CompositionTracer
import androidx.compose.runtime.InternalComposeTracingApi

/**
 * Counts how often each composable runs, by the name and line the compiler
 * gives it: `dev.healthlog.android.designsystem.HLCard (HLCard.kt:92)`.
 *
 * A motion is quiet when its frames only draw: what moves is read in the layout
 * or in the drawing, never in the composition. A composable that runs once for
 * every frame of it makes a phone stutter long before a test sees it.
 */
@OptIn(InternalComposeTracingApi::class)
class RecompositionCounter : CompositionTracer {
    private val runs = sortedMapOf<String, Int>()

    override fun traceEventStart(key: Int, dirty1: Int, dirty2: Int, info: String) {
        runs[info] = (runs[info] ?: 0) + 1
    }

    override fun traceEventEnd() = Unit

    override fun isTraceInProgress(): Boolean = true

    /** What ran while [block] did, and how often. Everything here is on the main thread, so nothing is missed. */
    fun during(block: () -> Unit): Map<String, Int> {
        runs.clear()
        Composer.setTracer(this)
        try {
            block()
        } finally {
            Composer.setTracer(null)
        }
        return runs.toMap()
    }
}
