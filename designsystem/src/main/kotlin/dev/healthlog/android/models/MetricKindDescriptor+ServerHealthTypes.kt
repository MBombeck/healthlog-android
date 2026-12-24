package dev.healthlog.android.models

import dev.healthlog.android.models.MetricKindDescriptor.FormatStyle
import dev.healthlog.android.models.MetricKindDescriptor.TileRenderHint
import dev.healthlog.android.models.MetricKindDescriptor.TrendPolarity

// Kinds of the health store the server keeps.

internal val serverHealthTypeDescriptors: List<MetricKindDescriptor> = listOf(
    MetricKindDescriptor(
        MetricKind.insulinDelivery, "syringe", title = "Insulin delivery", unitLabel = "measurements.unit.insulinUnits", TrendPolarity.neutral, TileRenderHint.scalar,
        supportsDrillDown = true, FormatStyle.decimal1, emptyStateCopy = "No data yet",
    ),
    MetricKindDescriptor(
        MetricKind.peakExpiratoryFlow, "lungs", title = "Peak expiratory flow", unitLabel = "L/min", TrendPolarity.neutral, TileRenderHint.scalar,
        supportsDrillDown = true, FormatStyle.integer, emptyStateCopy = "No data yet",
    ),
    MetricKindDescriptor(
        MetricKind.fev1, "lungs", title = "FEV1", unitLabel = "L", TrendPolarity.neutral, TileRenderHint.scalar,
        supportsDrillDown = true, FormatStyle.decimal2, emptyStateCopy = "No data yet",
    ),
    MetricKindDescriptor(
        MetricKind.fvc, "lungs", title = "Forced vital capacity", unitLabel = "L", TrendPolarity.neutral, TileRenderHint.scalar,
        supportsDrillDown = true, FormatStyle.decimal2, emptyStateCopy = "No data yet",
    ),
    MetricKindDescriptor(
        MetricKind.inhalerUsage, "lungs", title = "Inhaler usage", unitLabel = "measurements.unit.puffs", TrendPolarity.neutral, TileRenderHint.scalar,
        supportsDrillDown = true, FormatStyle.integer, emptyStateCopy = "No data yet",
    ),
    MetricKindDescriptor(
        MetricKind.runningPower, "bolt", title = "Running power", unitLabel = "W", TrendPolarity.neutral, TileRenderHint.scalar,
        supportsDrillDown = true, FormatStyle.integer, emptyStateCopy = "No data yet",
    ),
    MetricKindDescriptor(
        MetricKind.runningSpeed, "figure.run", title = "Running speed", unitLabel = "m/s", TrendPolarity.neutral, TileRenderHint.scalar,
        supportsDrillDown = true, FormatStyle.decimal2, emptyStateCopy = "No data yet",
    ),
    MetricKindDescriptor(
        MetricKind.runningStrideLength, "figure.run", title = "Running stride length", unitLabel = "m", TrendPolarity.neutral, TileRenderHint.scalar,
        supportsDrillDown = true, FormatStyle.decimal2, emptyStateCopy = "No data yet",
    ),
    MetricKindDescriptor(
        MetricKind.runningVerticalOscillation, "arrow.up.and.down", title = "Vertical oscillation", unitLabel = "cm", TrendPolarity.neutral, TileRenderHint.scalar,
        supportsDrillDown = true, FormatStyle.decimal1, emptyStateCopy = "No data yet",
    ),
    MetricKindDescriptor(
        MetricKind.runningGroundContactTime, "shoeprints.fill", title = "Ground contact time", unitLabel = "ms", TrendPolarity.neutral, TileRenderHint.scalar,
        supportsDrillDown = true, FormatStyle.integer, emptyStateCopy = "No data yet",
    ),
    MetricKindDescriptor(
        MetricKind.cyclingDistance, "bicycle", title = "Cycling distance", unitLabel = "m", TrendPolarity.higherIsBetter, TileRenderHint.scalar,
        supportsDrillDown = true, FormatStyle.groupedInteger, emptyStateCopy = "No data yet",
    ),
    MetricKindDescriptor(
        MetricKind.rowingDistance, "figure.rower", title = "Rowing distance", unitLabel = "m", TrendPolarity.higherIsBetter, TileRenderHint.scalar,
        supportsDrillDown = true, FormatStyle.groupedInteger, emptyStateCopy = "No data yet",
    ),
    MetricKindDescriptor(
        MetricKind.wheelchairPushes, "figure.roll", title = "Wheelchair pushes", unitLabel = "", TrendPolarity.neutral, TileRenderHint.scalar,
        supportsDrillDown = true, FormatStyle.groupedInteger, emptyStateCopy = "No data yet",
    ),
    MetricKindDescriptor(
        MetricKind.wheelchairDistance, "figure.roll", title = "Wheelchair distance", unitLabel = "m", TrendPolarity.neutral, TileRenderHint.scalar,
        supportsDrillDown = true, FormatStyle.groupedInteger, emptyStateCopy = "No data yet",
    ),
    MetricKindDescriptor(
        MetricKind.rowingSpeed, "figure.rower", title = "Rowing speed", unitLabel = "m/s", TrendPolarity.neutral, TileRenderHint.scalar,
        supportsDrillDown = true, FormatStyle.decimal2, emptyStateCopy = "No data yet",
    ),
    MetricKindDescriptor(
        MetricKind.physicalEffort, "flame", title = "Physical effort", unitLabel = "kcal/kg/h", TrendPolarity.neutral, TileRenderHint.scalar,
        supportsDrillDown = true, FormatStyle.decimal1, emptyStateCopy = "No data yet",
    ),
    MetricKindDescriptor(
        MetricKind.workoutEffortScore, "gauge.with.dots.needle.50percent", title = "Workout effort", unitLabel = "", TrendPolarity.neutral, TileRenderHint.scalar,
        supportsDrillDown = true, FormatStyle.decimal1, emptyStateCopy = "No data yet",
    ),
    MetricKindDescriptor(
        MetricKind.estimatedWorkoutEffortScore, "gauge.with.dots.needle.50percent", title = "Estimated workout effort", unitLabel = "", TrendPolarity.neutral, TileRenderHint.scalar,
        supportsDrillDown = true, FormatStyle.decimal1, emptyStateCopy = "No data yet",
    ),
    MetricKindDescriptor(
        MetricKind.hypertensionEvent, "heart.text.square", title = "Hypertension notification", unitLabel = "", TrendPolarity.neutral, TileRenderHint.scalar,
        supportsDrillDown = true, FormatStyle.integer, emptyStateCopy = "No events recorded",
    ),
    MetricKindDescriptor(
        MetricKind.lowCardioFitnessEvent, "heart.text.square", title = "Low cardio fitness notification", unitLabel = "", TrendPolarity.neutral, TileRenderHint.scalar,
        supportsDrillDown = true, FormatStyle.integer, emptyStateCopy = "No events recorded",
    ),
    MetricKindDescriptor(
        MetricKind.bleedingAfterMenopause, "drop", title = "Bleeding after menopause", unitLabel = "", TrendPolarity.neutral, TileRenderHint.scalar,
        supportsDrillDown = true, FormatStyle.integer, emptyStateCopy = "No events recorded",
    ),
    MetricKindDescriptor(
        MetricKind.menopausalState, "circle.dashed", title = "Menopausal state", unitLabel = "", TrendPolarity.neutral, TileRenderHint.scalar,
        supportsDrillDown = true, FormatStyle.integer, emptyStateCopy = "No data yet",
    ),
)
