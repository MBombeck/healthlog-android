package dev.healthlog.android.models

import dev.healthlog.android.models.MetricKindDescriptor.FormatStyle
import dev.healthlog.android.models.MetricKindDescriptor.TileRenderHint
import dev.healthlog.android.models.MetricKindDescriptor.TrendPolarity
import dev.healthlog.android.util.HLNumberFormat
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToLong

// Signals of a health store the web shows as well: they come through the server, nobody enters them by hand.

internal val additiveV1100Descriptors: List<MetricKindDescriptor> = listOf(
    MetricKindDescriptor(
        MetricKind.falls, "figure.fall", title = "Falls", unitLabel = "", TrendPolarity.lowerIsBetter, TileRenderHint.scalar,
        supportsDrillDown = true, FormatStyle.integer, emptyStateCopy = "Detected automatically by Apple Watch",
    ),
    MetricKindDescriptor(
        MetricKind.sixMinuteWalk, "figure.walk", title = "Six-minute walk", unitLabel = "m", TrendPolarity.higherIsBetter, TileRenderHint.scalar,
        supportsDrillDown = true, FormatStyle.integer, emptyStateCopy = "Estimated from your daily walks", titleCompact = "6-min walk",
    ),
    MetricKindDescriptor(
        MetricKind.stairAscentSpeed, "figure.stairs", title = "Stair ascent speed", unitLabel = "m/s", TrendPolarity.higherIsBetter, TileRenderHint.scalar,
        supportsDrillDown = true, FormatStyle.decimal2, emptyStateCopy = "Captured while climbing stairs with iPhone", titleCompact = "Stair up",
    ),
    MetricKindDescriptor(
        MetricKind.stairDescentSpeed, "figure.stairs", title = "Stair descent speed", unitLabel = "m/s", TrendPolarity.higherIsBetter, TileRenderHint.scalar,
        supportsDrillDown = true, FormatStyle.decimal2, emptyStateCopy = "Captured while descending stairs with iPhone", titleCompact = "Stair down",
    ),
    MetricKindDescriptor(
        MetricKind.breathingDisturbances, "lungs", title = "Breathing disturbances", unitLabel = "", TrendPolarity.lowerIsBetter, TileRenderHint.scalar,
        supportsDrillDown = true, FormatStyle.integer, emptyStateCopy = "Measured overnight by Apple Watch", titleCompact = "Breathing",
    ),
    MetricKindDescriptor(
        MetricKind.cardioRecovery, "heart.fill", title = "Cardio recovery", unitLabel = "bpm", TrendPolarity.higherIsBetter, TileRenderHint.scalar,
        supportsDrillDown = true, FormatStyle.integer, emptyStateCopy = "Measured after a workout by Apple Watch", titleCompact = "Recovery",
    ),
    MetricKindDescriptor(
        MetricKind.wristTemperature, "thermometer.medium", title = "Wrist temperature", unitLabel = "°C", TrendPolarity.neutral, TileRenderHint.scalar,
        supportsDrillDown = true, FormatStyle.decimal1, emptyStateCopy = "Measured overnight by Apple Watch", titleCompact = "Wrist temp",
    ),
    MetricKindDescriptor(
        MetricKind.averageHeartRate, "heart", title = "Average heart rate", unitLabel = "bpm", TrendPolarity.neutral, TileRenderHint.scalar,
        supportsDrillDown = true, FormatStyle.integer, emptyStateCopy = "Recorded by WHOOP", titleCompact = "Avg HR",
    ),
    MetricKindDescriptor(
        MetricKind.maxHeartRate, "heart.fill", title = "Max heart rate", unitLabel = "bpm", TrendPolarity.neutral, TileRenderHint.scalar,
        supportsDrillDown = true, FormatStyle.integer, emptyStateCopy = "Recorded by WHOOP", titleCompact = "Max HR",
    ),
    MetricKindDescriptor(
        MetricKind.sleepDisturbanceCount, "moon.zzz", title = "Sleep disturbances", unitLabel = "", TrendPolarity.lowerIsBetter, TileRenderHint.scalar,
        supportsDrillDown = true, FormatStyle.integer, emptyStateCopy = "Recorded by WHOOP", titleCompact = "Disturbances",
    ),
)

internal val sourceFixedV1171Descriptors: List<MetricKindDescriptor> = listOf(
    MetricKindDescriptor(
        MetricKind.ansCharge, "bolt.heart", title = "Autonomic charge", unitLabel = "", TrendPolarity.higherIsBetter, TileRenderHint.scalar,
        supportsDrillDown = true, FormatStyle.decimal1, emptyStateCopy = "Recorded by Polar", titleCompact = "ANS charge",
    ),
    MetricKindDescriptor(
        MetricKind.cardioLoad, "figure.run", title = "Cardio load", unitLabel = "", TrendPolarity.neutral, TileRenderHint.scalar,
        supportsDrillDown = true, FormatStyle.integer, emptyStateCopy = "Recorded by Polar", titleCompact = "Cardio load",
    ),
    MetricKindDescriptor(
        MetricKind.sleepScore, "moon.stars.fill", title = "Sleep score", unitLabel = "", TrendPolarity.higherIsBetter, TileRenderHint.scalar,
        supportsDrillDown = true, FormatStyle.integer, emptyStateCopy = "Recorded by your sleep tracker", titleCompact = "Sleep score",
    ),
    MetricKindDescriptor(
        MetricKind.bodyTemperatureDeviation, "thermometer.variable", title = "Body temperature deviation", unitLabel = "°C", TrendPolarity.neutral, TileRenderHint.scalar,
        supportsDrillDown = true, FormatStyle.signedDecimal1, emptyStateCopy = "Recorded by Oura", titleCompact = "Temp deviation", secondaryHint = "Deviation from baseline",
    ),
)

/** "+0.3" and "−0.3": a distance from the person's own baseline. Rounded first, so −0.04 reads as 0.0. */
fun MetricKindDescriptor.Companion.formatSignedDecimal1(value: Double, locale: Locale = Locale.getDefault()): String {
    val rounded = (value * 10).roundToLong() / 10.0
    val magnitude = HLNumberFormat.decimal(abs(rounded), fractionDigits = 1, locale = locale)
    return when {
        rounded > 0 -> "+$magnitude"
        rounded < 0 -> "\u2212$magnitude"
        else -> magnitude
    }
}
