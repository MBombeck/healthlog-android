package dev.healthlog.android.screens.mood

import dev.healthlog.android.designsystem.HLValueFormat
import dev.healthlog.android.models.SeriesReferenceLine
import dev.healthlog.android.util.localized
import dev.healthlog.android.util.rounded
import java.time.Instant

/** The rules of the trend chart; the chart itself is in the feature module. */
object MoodTrendChart {
    data class Entry(val date: Instant, val score: Int)

    /** A tick and a word at every other level only: five words do not fit. */
    val axisTicks: List<Double> = listOf(1.0, 3.0, 5.0)

    fun axisLabel(value: Double): String {
        val level = value.rounded().toInt()
        return if (level in 1..5 && level % 2 != 0) MoodCopy.scoreLabel(level) else ""
    }

    /** "Ø 3,4" */
    fun meanLabel(mean: Double): String = localized("Ø %@", HLValueFormat.number(mean, fractionDigits = 1..1))

    /** The one line across the chart. */
    fun meanLine(mean: Double?): List<SeriesReferenceLine> = listOfNotNull(
        mean?.let {
            SeriesReferenceLine(
                value = it, kind = SeriesReferenceLine.Kind.unknown, source = SeriesReferenceLine.Source.clinical,
                appliesTo = SeriesReferenceLine.AppliesTo.`value`, labelKey = "", label = meanLabel(it),
            )
        },
    )
}
