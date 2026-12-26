package dev.healthlog.android.screens.medications

import dev.healthlog.android.models.MedicationEfficacyDTO
import dev.healthlog.android.models.RecordedNumber
import dev.healthlog.android.models.ServerFeatureKey
import dev.healthlog.android.models.ServerFeatureKeys
import dev.healthlog.android.models.resultText
import dev.healthlog.android.util.localized

/** Before and after the start of a medication, in the words of the server where it sends them, else in the app's own with the server's figures. */
data class MedicationEfficacyComparison(
    val sentence: String?,
    val isServerWorded: Boolean,
    val direction: Direction?,
    val means: Means?,
    val counts: String?,
    /** False where one side has too few readings. */
    val isComparison: Boolean,
) {
    enum class Direction(val symbolName: String) {
        lower("arrow.down"),
        higher("arrow.up"),
        unchanged("equal"),
    }

    data class Means(val before: String, val after: String)

    companion object {
        fun of(
            target: MedicationEfficacyDTO.Target,
            minWeeksPerSide: Int,
            resultOffered: Boolean = ServerFeatureKeys.isOpen(ServerFeatureKey.efficacyResult),
        ): MedicationEfficacyComparison {
            val beforeAfter = target.beforeAfter
            val before = beforeAfter.before
            val after = beforeAfter.after
            val delta = beforeAfter.delta
            if (!beforeAfter.isRenderable || before == null || after == null || delta == null) {
                return MedicationEfficacyComparison(
                    sentence = if (resultOffered) target.resultText else insufficientText(beforeAfter.reason, minWeeksPerSide),
                    isServerWorded = resultOffered, direction = null, means = null, counts = null, isComparison = false,
                )
            }
            val counts = localized("med.wirkung.beforeAfter.counts", before.count, after.count)
            val beforeMean = format(before.mean, target.unit)
            val afterMean = format(after.mean, target.unit)
            if (resultOffered) {
                return MedicationEfficacyComparison(
                    target.resultText, isServerWorded = true, direction = Direction.entries.firstOrNull { it.name == target.result?.direction },
                    means = Means(beforeMean, afterMean), counts = counts, isComparison = true,
                )
            }
            val sign = if (delta.mean > 0) "+" else ""
            return MedicationEfficacyComparison(
                localized("med.wirkung.beforeAfter.summary", beforeMean, afterMean, "$sign${format(delta.mean, target.unit)}"),
                isServerWorded = false, direction = null, means = null, counts = counts, isComparison = true,
            )
        }

        fun insufficientText(reason: String?, minWeeksPerSide: Int): String = when (reason) {
            "insufficient_before" -> localized("med.wirkung.beforeAfter.needBefore", minWeeksPerSide)
            "insufficient_after" -> localized("med.wirkung.beforeAfter.needAfter", minWeeksPerSide)
            "no_start" -> localized("med.wirkung.beforeAfter.needStart")
            else -> localized("med.wirkung.beforeAfter.needData", minWeeksPerSide)
        }

        fun format(value: Double, unit: String?): String {
            val number = RecordedNumber.statisticText(value, fractionDigits = 1)
            return if (unit.isNullOrEmpty()) number else "$number $unit"
        }
    }
}
