package dev.healthlog.android.models

import dev.healthlog.android.models.MetricKindDescriptor.FormatStyle
import dev.healthlog.android.models.MetricKindDescriptor.TileRenderHint
import dev.healthlog.android.models.MetricKindDescriptor.TrendPolarity

// Values that had no name of their own.

internal val auditB4Descriptors: List<MetricKindDescriptor> = listOf(
    MetricKindDescriptor(
        MetricKind.audioExposureEvent, "ear.trianglebadge.exclamationmark", title = "Loud audio notification", unitLabel = "", TrendPolarity.lowerIsBetter, TileRenderHint.scalar,
        supportsDrillDown = true, FormatStyle.integer, emptyStateCopy = "No loud-audio notifications recorded", titleCompact = "Audio alert", secondaryHint = "Recorded as an occurrence — the date is what matters",
    ),
    MetricKindDescriptor(
        MetricKind.unknown, "questionmark.square.dashed", title = "Unknown metric", unitLabel = "", TrendPolarity.neutral, TileRenderHint.scalar,
        supportsDrillDown = false, FormatStyle.decimal1, emptyStateCopy = "Nothing recorded", secondaryHint = "This app version doesn't know this measurement yet",
    ),
)
