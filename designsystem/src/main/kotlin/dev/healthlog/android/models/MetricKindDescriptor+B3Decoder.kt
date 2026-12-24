package dev.healthlog.android.models

import dev.healthlog.android.models.MetricKindDescriptor.FormatStyle
import dev.healthlog.android.models.MetricKindDescriptor.TileRenderHint
import dev.healthlog.android.models.MetricKindDescriptor.TrendPolarity

// Scores of questionnaires and wearables, parts of a sleep score, and events that only happen.

private const val eventOccurrenceHint = "Recorded as an occurrence — the date is what matters"

private val screenerDescriptors: List<MetricKindDescriptor> = listOf(
    MetricKindDescriptor(
        MetricKind.phq9Score, "list.clipboard", title = "PHQ-9 score", unitLabel = "/ 27", TrendPolarity.lowerIsBetter, TileRenderHint.scalar,
        supportsDrillDown = true, FormatStyle.integer, emptyStateCopy = "Complete a PHQ-9 questionnaire to see your score here", titleCompact = "PHQ-9", secondaryHint = "Calculated from your answers",
    ),
    MetricKindDescriptor(
        MetricKind.gad7Score, "list.clipboard", title = "GAD-7 score", unitLabel = "/ 21", TrendPolarity.lowerIsBetter, TileRenderHint.scalar,
        supportsDrillDown = true, FormatStyle.integer, emptyStateCopy = "Complete a GAD-7 questionnaire to see your score here", titleCompact = "GAD-7", secondaryHint = "Calculated from your answers",
    ),
    MetricKindDescriptor(
        MetricKind.who5Score, "face.smiling", title = "WHO-5 well-being", unitLabel = "/ 25", TrendPolarity.higherIsBetter, TileRenderHint.scalar,
        supportsDrillDown = true, FormatStyle.integer, emptyStateCopy = "Complete a WHO-5 questionnaire to see your score here", titleCompact = "WHO-5", secondaryHint = "Calculated from your answers",
    ),
    MetricKindDescriptor(
        MetricKind.sciScore, "bed.double", title = "Sleep Condition Indicator", unitLabel = "/ 32", TrendPolarity.higherIsBetter, TileRenderHint.scalar,
        supportsDrillDown = true, FormatStyle.integer, emptyStateCopy = "Complete a sleep questionnaire to see your score here", titleCompact = "SCI", secondaryHint = "Calculated from your answers",
    ),
)

private val wearableScoreDescriptors: List<MetricKindDescriptor> = listOf(
    MetricKindDescriptor(
        MetricKind.recoveryScore, "arrow.clockwise.heart", title = "Recovery", unitLabel = "%", TrendPolarity.higherIsBetter, TileRenderHint.scalar,
        supportsDrillDown = true, FormatStyle.integer, emptyStateCopy = "Connect a wearable to see your recovery score",
    ),
    MetricKindDescriptor(
        MetricKind.stressScore, "waveform.path.ecg", title = "measurements.typeStressScore", unitLabel = "", TrendPolarity.lowerIsBetter, TileRenderHint.scalar,
        supportsDrillDown = true, FormatStyle.integer, emptyStateCopy = "Connect a wearable to see your stress score",
    ),
    MetricKindDescriptor(
        MetricKind.strainScore, "flame", title = "measurements.typeStrainScore", unitLabel = "", TrendPolarity.neutral, TileRenderHint.scalar,
        supportsDrillDown = true, FormatStyle.integer, emptyStateCopy = "Connect a wearable to see your strain score",
    ),
    MetricKindDescriptor(
        MetricKind.hrvRMSSD, "waveform.path", title = "HRV (RMSSD)", unitLabel = "ms", TrendPolarity.higherIsBetter, TileRenderHint.scalar,
        supportsDrillDown = true, FormatStyle.decimal1, emptyStateCopy = "Connect a wearable to see your RMSSD", titleCompact = "RMSSD", secondaryHint = "Measured differently than Apple Health's HRV",
    ),
    MetricKindDescriptor(
        MetricKind.dayStrain, "flame", title = "Day strain", unitLabel = "metric.strain.ofTwentyOne", TrendPolarity.neutral, TileRenderHint.scalar,
        supportsDrillDown = true, FormatStyle.decimal1, emptyStateCopy = "Connect a wearable to see your day strain",
    ),
    MetricKindDescriptor(
        MetricKind.workoutStrain, "figure.run", title = "Workout strain", unitLabel = "metric.strain.ofTwentyOne", TrendPolarity.neutral, TileRenderHint.scalar,
        supportsDrillDown = true, FormatStyle.decimal1, emptyStateCopy = "Connect a wearable to see your workout strain",
    ),
    MetricKindDescriptor(
        MetricKind.energyExpenditureKJ, "bolt", title = "Energy expenditure", unitLabel = "kcal", TrendPolarity.neutral, TileRenderHint.scalar,
        supportsDrillDown = true, FormatStyle.groupedInteger, emptyStateCopy = "Connect a wearable to see your energy expenditure",
    ),
    MetricKindDescriptor(
        MetricKind.resilience, "shield.lefthalf.filled", title = "Resilience", unitLabel = "", TrendPolarity.higherIsBetter, TileRenderHint.scalar,
        supportsDrillDown = true, FormatStyle.integer, emptyStateCopy = "Connect a wearable to see your resilience",
    ),
)

private val sleepSubScoreDescriptors: List<MetricKindDescriptor> = listOf(
    MetricKindDescriptor(
        MetricKind.sleepPerformance, "moon.zzz", title = "Sleep performance", unitLabel = "%", TrendPolarity.higherIsBetter, TileRenderHint.scalar,
        supportsDrillDown = true, FormatStyle.integer, emptyStateCopy = "Connect a wearable to see your sleep performance",
    ),
    MetricKindDescriptor(
        MetricKind.sleepEfficiency, "moon.zzz", title = "Sleep efficiency", unitLabel = "%", TrendPolarity.higherIsBetter, TileRenderHint.scalar,
        supportsDrillDown = true, FormatStyle.integer, emptyStateCopy = "Connect a wearable to see your sleep efficiency",
    ),
    MetricKindDescriptor(
        MetricKind.sleepConsistency, "calendar.badge.clock", title = "Sleep consistency", unitLabel = "%", TrendPolarity.higherIsBetter, TileRenderHint.scalar,
        supportsDrillDown = true, FormatStyle.integer, emptyStateCopy = "Connect a wearable to see your sleep consistency",
    ),
    MetricKindDescriptor(
        MetricKind.sleepNeed, "hourglass", title = "Sleep need", unitLabel = "min", TrendPolarity.neutral, TileRenderHint.scalar,
        supportsDrillDown = true, FormatStyle.groupedInteger, emptyStateCopy = "Connect a wearable to see your sleep need",
    ),
    MetricKindDescriptor(
        MetricKind.sleepDebt, "bed.double", title = "Sleep debt", unitLabel = "min", TrendPolarity.lowerIsBetter, TileRenderHint.scalar,
        supportsDrillDown = true, FormatStyle.groupedInteger, emptyStateCopy = "Connect a wearable to see your sleep debt",
    ),
)

private val categoricalEventDescriptors: List<MetricKindDescriptor> = listOf(
    MetricKindDescriptor(
        MetricKind.irregularRhythmNotification, "waveform.path.ecg.rectangle", title = "Irregular rhythm notification", unitLabel = "", TrendPolarity.lowerIsBetter, TileRenderHint.scalar,
        supportsDrillDown = true, FormatStyle.integer, emptyStateCopy = "No notifications recorded", titleCompact = "Irregular rhythm", secondaryHint = eventOccurrenceHint,
    ),
    MetricKindDescriptor(
        MetricKind.highHeartRateEvent, "arrow.up.heart", title = "High heart rate event", unitLabel = "", TrendPolarity.lowerIsBetter, TileRenderHint.scalar,
        supportsDrillDown = true, FormatStyle.integer, emptyStateCopy = "No events recorded", titleCompact = "High heart rate", secondaryHint = eventOccurrenceHint,
    ),
    MetricKindDescriptor(
        MetricKind.lowHeartRateEvent, "arrow.down.heart", title = "Low heart rate event", unitLabel = "", TrendPolarity.lowerIsBetter, TileRenderHint.scalar,
        supportsDrillDown = true, FormatStyle.integer, emptyStateCopy = "No events recorded", titleCompact = "Low heart rate", secondaryHint = eventOccurrenceHint,
    ),
    MetricKindDescriptor(
        MetricKind.walkingSteadinessEvent, "figure.walk.motion", title = "Walking steadiness notification", unitLabel = "", TrendPolarity.lowerIsBetter, TileRenderHint.scalar,
        supportsDrillDown = true, FormatStyle.integer, emptyStateCopy = "No notifications recorded", titleCompact = "Steadiness alert", secondaryHint = eventOccurrenceHint,
    ),
    MetricKindDescriptor(
        MetricKind.breathingDisturbanceEvent, "lungs", title = "Breathing disturbance event", unitLabel = "", TrendPolarity.lowerIsBetter, TileRenderHint.scalar,
        supportsDrillDown = true, FormatStyle.integer, emptyStateCopy = "No events recorded", titleCompact = "Breathing event", secondaryHint = eventOccurrenceHint,
    ),
)

internal val b3DecoderDescriptors: List<MetricKindDescriptor> = screenerDescriptors + wearableScoreDescriptors + sleepSubScoreDescriptors + categoricalEventDescriptors
