package dev.healthlog.android.screens.insights

import androidx.compose.runtime.Composable
import dev.healthlog.android.models.MetricKind

/**
 * The ways from the insights to pages of other modules, filled in by the
 * shell. iOS reaches all of them from the environment.
 */
class InsightsDoors(
    val openMetric: (MetricKind) -> Unit = {},
    val openMood: () -> Unit = {},
    val openCycle: () -> Unit = {},
    val openTimeline: () -> Unit = {},
    /** The self-checks with the numbers to call. A page the health score pushes inside its sheet, so back leads to the score. */
    val mentalWellbeing: @Composable () -> Unit = {},
    /** Which parts count toward the health score, pushed the same way. */
    val healthScoreSettings: @Composable () -> Unit = {},
    /** Which sections the insights show. */
    val openCustomization: () -> Unit = {},
    /** The laboratory. */
    val openLabs: () -> Unit = {},
    /** Opens the coach. Null as long as the app has none, and then nothing offers it. */
    val askCoach: (() -> Unit)? = null,
)
