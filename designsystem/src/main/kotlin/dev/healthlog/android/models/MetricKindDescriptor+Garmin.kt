package dev.healthlog.android.models

import dev.healthlog.android.models.MetricKindDescriptor.FormatStyle
import dev.healthlog.android.models.MetricKindDescriptor.TileRenderHint
import dev.healthlog.android.models.MetricKindDescriptor.TrendPolarity

// Readings of a Garmin watch.

internal val garminDescriptors: List<MetricKindDescriptor> = listOf(
    MetricKindDescriptor(
        MetricKind.bodyBattery, "battery.75percent", title = "Body Battery", unitLabel = "", TrendPolarity.higherIsBetter, TileRenderHint.scalar,
        supportsDrillDown = true, FormatStyle.integer, emptyStateCopy = "Connect Garmin to see your Body Battery",
    ),
    MetricKindDescriptor(
        MetricKind.stressLevel, "waveform.path.ecg", title = "Stress level", unitLabel = "", TrendPolarity.lowerIsBetter, TileRenderHint.scalar,
        supportsDrillDown = true, FormatStyle.integer, emptyStateCopy = "Connect Garmin to see your stress level",
    ),
    MetricKindDescriptor(
        MetricKind.trainingReadiness, "figure.run.circle", title = "Training readiness", unitLabel = "", TrendPolarity.higherIsBetter, TileRenderHint.scalar,
        supportsDrillDown = true, FormatStyle.integer, emptyStateCopy = "No training readiness recorded yet",
    ),
    MetricKindDescriptor(
        MetricKind.acuteTrainingLoad, "chart.bar", title = "Acute training load", unitLabel = "", TrendPolarity.neutral, TileRenderHint.scalar,
        supportsDrillDown = true, FormatStyle.groupedInteger, emptyStateCopy = "No training load recorded yet",
    ),
)
