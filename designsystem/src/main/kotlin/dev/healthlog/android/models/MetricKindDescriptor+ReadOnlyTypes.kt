package dev.healthlog.android.models

import dev.healthlog.android.models.MetricKindDescriptor.FormatStyle
import dev.healthlog.android.models.MetricKindDescriptor.TileRenderHint
import dev.healthlog.android.models.MetricKindDescriptor.TrendPolarity

// Kinds the app reads and never writes.

internal val readOnlyTypeDescriptors: List<MetricKindDescriptor> = listOf(
    MetricKindDescriptor(
        MetricKind.bloodKetones, "drop.halffull", title = "Blood ketones", unitLabel = "mmol/L", TrendPolarity.neutral, TileRenderHint.scalar,
        supportsDrillDown = true, FormatStyle.decimal1, emptyStateCopy = "No blood ketones recorded yet",
    ),
    MetricKindDescriptor(
        MetricKind.basalEnergy, "flame", title = "Resting energy", unitLabel = "kcal", TrendPolarity.neutral, TileRenderHint.scalar,
        supportsDrillDown = true, FormatStyle.groupedInteger, emptyStateCopy = "No resting energy recorded yet",
    ),
    MetricKindDescriptor(
        MetricKind.indoorCO2, "wind", title = "Indoor CO₂", unitLabel = "ppm", TrendPolarity.neutral, TileRenderHint.scalar,
        supportsDrillDown = true, FormatStyle.groupedInteger, emptyStateCopy = "No indoor CO₂ readings yet",
    ),
    MetricKindDescriptor(
        MetricKind.indoorTemperature, "thermometer.medium", title = "Indoor temperature", unitLabel = "°C", TrendPolarity.neutral, TileRenderHint.scalar,
        supportsDrillDown = true, FormatStyle.decimal1, emptyStateCopy = "No indoor temperature readings yet",
    ),
    MetricKindDescriptor(
        MetricKind.indoorHumidity, "humidity", title = "Indoor humidity", unitLabel = "%", TrendPolarity.neutral, TileRenderHint.scalar,
        supportsDrillDown = true, FormatStyle.integer, emptyStateCopy = "No indoor humidity readings yet",
    ),
)
