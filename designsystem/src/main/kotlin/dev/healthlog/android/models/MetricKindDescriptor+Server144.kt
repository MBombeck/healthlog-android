package dev.healthlog.android.models

import dev.healthlog.android.models.MetricKindDescriptor.FormatStyle
import dev.healthlog.android.models.MetricKindDescriptor.TileRenderHint
import dev.healthlog.android.models.MetricKindDescriptor.TrendPolarity

// Kinds since server 1.44.

internal val server144Descriptors: List<MetricKindDescriptor> = listOf(
    MetricKindDescriptor(
        MetricKind.exerciseMinutes, "figure.run", title = "Exercise minutes", unitLabel = "min", TrendPolarity.higherIsBetter, TileRenderHint.scalar,
        supportsDrillDown = true, FormatStyle.integer, emptyStateCopy = "Exercise minutes arrive from Apple Health",
    ),
    MetricKindDescriptor(
        MetricKind.standMinutes, "figure.stand", title = "Standing minutes", unitLabel = "min", TrendPolarity.higherIsBetter, TileRenderHint.scalar,
        supportsDrillDown = true, FormatStyle.integer, emptyStateCopy = "Standing minutes arrive from Apple Health",
    ),
    MetricKindDescriptor(
        MetricKind.standHours, "figure.stand.line.dotted.figure.stand", title = "Stand hours", unitLabel = "hours", TrendPolarity.higherIsBetter, TileRenderHint.scalar,
        supportsDrillDown = true, FormatStyle.integer, emptyStateCopy = "Stand hours arrive from Apple Health",
    ),
    MetricKindDescriptor(
        MetricKind.mindfulMinutes, "wind", title = "Mindful minutes", unitLabel = "min", TrendPolarity.higherIsBetter, TileRenderHint.scalar,
        supportsDrillDown = true, FormatStyle.integer, emptyStateCopy = "Mindful minutes arrive from Apple Health",
    ),
    MetricKindDescriptor(
        MetricKind.stateOfMindValence, "face.smiling", title = "State of mind", unitLabel = "", TrendPolarity.neutral, TileRenderHint.scalar,
        supportsDrillDown = true, FormatStyle.decimal2, emptyStateCopy = "State of mind arrives from Apple Health",
    ),
    MetricKindDescriptor(
        MetricKind.afibBurden, "heart.text.square", title = "AFib burden", unitLabel = "%", TrendPolarity.neutral, TileRenderHint.scalar,
        supportsDrillDown = true, FormatStyle.decimal1, emptyStateCopy = "AFib burden arrives from Apple Health",
    ),
)
