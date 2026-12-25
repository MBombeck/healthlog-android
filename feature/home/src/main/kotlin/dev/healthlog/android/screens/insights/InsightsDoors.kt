package dev.healthlog.android.screens.insights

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
    val openMentalWellbeing: () -> Unit = {},
    /** Which parts count toward the health score. */
    val openHealthScoreSettings: () -> Unit = {},
    /** Which sections the insights show. */
    val openCustomization: () -> Unit = {},
    /** The laboratory. */
    val openLabs: () -> Unit = {},
    /** Opens the coach. Null as long as the app has none, and then nothing offers it. */
    val askCoach: (() -> Unit)? = null,
)
