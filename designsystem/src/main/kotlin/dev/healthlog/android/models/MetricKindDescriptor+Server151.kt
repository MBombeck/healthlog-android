package dev.healthlog.android.models

import dev.healthlog.android.models.MetricKindDescriptor.FormatStyle
import dev.healthlog.android.models.MetricKindDescriptor.TileRenderHint
import dev.healthlog.android.models.MetricKindDescriptor.TrendPolarity

// Kinds since server 1.51.

internal val server151Descriptors: List<MetricKindDescriptor> = listOf(
    MetricKindDescriptor(
        MetricKind.extracellularWater, "drop", title = "Extracellular water", unitLabel = "kg", TrendPolarity.neutral, TileRenderHint.scalar,
        supportsDrillDown = true, FormatStyle.decimal1, emptyStateCopy = "No data yet",
    ),
    MetricKindDescriptor(
        MetricKind.intracellularWater, "drop", title = "Intracellular water", unitLabel = "kg", TrendPolarity.neutral, TileRenderHint.scalar,
        supportsDrillDown = true, FormatStyle.decimal1, emptyStateCopy = "No data yet",
    ),
    MetricKindDescriptor(
        MetricKind.nerveResponseScore, "waveform.path", title = "Nerve response score", unitLabel = "", TrendPolarity.neutral, TileRenderHint.scalar,
        supportsDrillDown = true, FormatStyle.integer, emptyStateCopy = "No data yet",
    ),
    MetricKindDescriptor(
        MetricKind.moderateActivityMinutes, "figure.walk", title = "Moderate activity", unitLabel = "min", TrendPolarity.neutral, TileRenderHint.scalar,
        supportsDrillDown = true, FormatStyle.integer, emptyStateCopy = "No data yet",
    ),
    MetricKindDescriptor(
        MetricKind.vigorousActivityMinutes, "figure.run", title = "Vigorous activity", unitLabel = "min", TrendPolarity.neutral, TileRenderHint.scalar,
        supportsDrillDown = true, FormatStyle.integer, emptyStateCopy = "No data yet",
    ),
    MetricKindDescriptor(
        MetricKind.sleepQualitySelf, "moon", title = "measurements.typeSleepQualitySelf", unitLabel = "", TrendPolarity.neutral, TileRenderHint.scalar,
        supportsDrillDown = true, FormatStyle.integer, emptyStateCopy = "No data yet",
    ),
)
