package dev.healthlog.android.models

import dev.healthlog.android.models.MetricKindDescriptor.FormatStyle
import dev.healthlog.android.models.MetricKindDescriptor.TileRenderHint
import dev.healthlog.android.models.MetricKindDescriptor.TrendPolarity

// Clinical values of the server: grip, pain, waist and the like.

internal val v125ClinicalDescriptors: List<MetricKindDescriptor> = listOf(
    MetricKindDescriptor(
        MetricKind.painNRS, "bandage.fill", title = "Pain", unitLabel = "/ 10", TrendPolarity.lowerIsBetter, TileRenderHint.scalar,
        supportsDrillDown = true, FormatStyle.integer, emptyStateCopy = "Rate your pain from 0 to 10", titleCompact = "Pain",
    ),
    MetricKindDescriptor(
        MetricKind.gripStrength, "hand.raised.fill", title = "Grip strength", unitLabel = "kg", TrendPolarity.higherIsBetter, TileRenderHint.scalar,
        supportsDrillDown = true, FormatStyle.decimal1, emptyStateCopy = "Measure your grip with a dynamometer", titleCompact = "Grip",
    ),
    MetricKindDescriptor(
        MetricKind.waistCircumference, "ruler.fill", title = "Waist circumference", unitLabel = "cm", TrendPolarity.lowerIsBetter, TileRenderHint.scalar,
        supportsDrillDown = true, FormatStyle.decimal1, emptyStateCopy = "Measure your waist with a tape", titleCompact = "Waist",
    ),
    MetricKindDescriptor(
        MetricKind.waistToHeight, "divide", title = "Waist-to-height ratio", unitLabel = "", TrendPolarity.lowerIsBetter, TileRenderHint.scalar,
        supportsDrillDown = true, FormatStyle.decimal2, emptyStateCopy = "Derived from waist and height", titleCompact = "Waist / height",
    ),
)
