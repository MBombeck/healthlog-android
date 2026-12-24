package dev.healthlog.android.models.custommetrics

import dev.healthlog.android.util.HLNumberFormat
import dev.healthlog.android.util.characterCount
import dev.healthlog.android.util.trimmingWhitespacesAndNewlines

/** Where a value lies in the range the person set. Informative, never an alarm. */
enum class CustomMetricBandStatus {
    /** Also on a limit. */
    inBand,
    below,
    above,

    /** No limit, or no number. */
    unknown,
}

/** One limit alone is enough. A range that is turned around says nothing. */
fun CustomMetricDTO.bandStatus(`for`: Double?): CustomMetricBandStatus {
    val low = targetLow
    val high = targetHigh
    return when {
        `for` == null || !`for`.isFinite() -> CustomMetricBandStatus.unknown
        low == null && high == null -> CustomMetricBandStatus.unknown
        low != null && high != null && low > high -> CustomMetricBandStatus.unknown
        low != null && `for` < low -> CustomMetricBandStatus.below
        high != null && `for` > high -> CustomMetricBandStatus.above
        else -> CustomMetricBandStatus.inBand
    }
}

val CustomMetricDTO.latestBandStatus: CustomMetricBandStatus
    get() = bandStatus(`for` = latest?.value)

/** By the range of today, unlike the unit: whoever moves the goal means all of the history. */
fun CustomMetricEntryDTO.bandStatus(`in`: CustomMetricDTO): CustomMetricBandStatus = `in`.bandStatus(`for` = value)

/** A value as every place writes it. */
object CustomMetricFormat {
    const val absentPlaceholder = "—"

    /** Decimals when the metric names none. */
    val defaultFractionRange = 0..2

    fun number(value: Double, decimals: Int?): String =
        if (decimals == null) {
            HLNumberFormat.decimalMaximumFractionDigits(value, maximumFractionDigits = defaultFractionRange.last)
        } else {
            HLNumberFormat.decimal(value, fractionDigits = decimals.coerceIn(0, 6))
        }

    fun text(value: Double?, unit: String, decimals: Int?): String {
        if (value == null) return absentPlaceholder
        val formatted = number(value, decimals)
        return if (unit.isEmpty()) formatted else "$formatted $unit"
    }
}

fun CustomMetricEntryDTO.displayValue(decimals: Int?): String = CustomMetricFormat.text(value = value, unit = unit, decimals = decimals)

/** In the unit it was logged with. */
val CustomMetricDTO.latestDisplayValue: String
    get() = CustomMetricFormat.text(value = latest?.value, unit = latest?.unit ?: unit, decimals = decimals)

/** "60 to 80 kg", "≥ 60 kg", "≤ 80 kg" */
val CustomMetricDTO.targetBandDescription: String?
    get() {
        val low = targetLow?.let { CustomMetricFormat.number(it, decimals) }
        val high = targetHigh?.let { CustomMetricFormat.number(it, decimals) }
        val suffix = if (unit.isEmpty()) "" else " $unit"
        return when {
            low != null && high != null -> HLNumberFormat.range(low, high) + suffix
            low != null -> "≥ $low$suffix"
            high != null -> "≤ $high$suffix"
            else -> null
        }
    }

/** What the server would refuse, said before anything is sent. */
object CustomMetricValidation {
    const val nameMaxLength = 120
    const val unitMaxLength = 40
    const val descriptionMaxLength = 2000
    const val noteMaxLength = 2000
    val decimalsRange = 0..6

    enum class Failure { nameEmpty, nameTooLong, unitEmpty, unitTooLong, descriptionTooLong, decimalsOutOfRange, invertedTargetBand }

    /** Null when it can be saved. */
    fun validate(name: String, unit: String, targetLow: Double?, targetHigh: Double?, decimals: Int?, description: String?): Failure? {
        val trimmedName = name.trimmingWhitespacesAndNewlines()
        val trimmedUnit = unit.trimmingWhitespacesAndNewlines()
        return when {
            trimmedName.isEmpty() -> Failure.nameEmpty
            trimmedName.characterCount > nameMaxLength -> Failure.nameTooLong
            trimmedUnit.isEmpty() -> Failure.unitEmpty
            trimmedUnit.characterCount > unitMaxLength -> Failure.unitTooLong
            description != null && description.trimmingWhitespacesAndNewlines().characterCount > descriptionMaxLength -> Failure.descriptionTooLong
            decimals != null && decimals !in decimalsRange -> Failure.decimalsOutOfRange
            targetLow != null && targetHigh != null && targetLow > targetHigh -> Failure.invertedTargetBand
            else -> null
        }
    }
}
