package dev.healthlog.android.screens.mood

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import dev.healthlog.android.designsystem.HLStatCell
import dev.healthlog.android.designsystem.HLStatGrid
import dev.healthlog.android.designsystem.HLValueFormat
import dev.healthlog.android.models.MoodStability
import dev.healthlog.android.util.localized

internal object MoodStabilitySection {
    /** What there is no figure for has no cell. */
    fun cells(stability: MoodStability?, entryCount: Int, windowLabel: String): List<HLStatCell> = listOfNotNull(
        stability?.let {
            HLStatCell(label = localized("Stability"), value = HLValueFormat.number(it.score.toDouble(), fractionDigits = 0..0), unit = bandLabel(it.band))
        },
        if (entryCount <= 0) {
            null
        } else {
            HLStatCell(label = localized("Entries"), value = HLValueFormat.number(entryCount.toDouble(), fractionDigits = 0..0), unit = windowLabel)
        },
    )

    fun bandLabel(`for`: MoodStability.Band): String = when (`for`) {
        MoodStability.Band.verySteady -> localized("Very steady")
        MoodStability.Band.steady -> localized("Steady")
        MoodStability.Band.variable -> localized("Variable")
        MoodStability.Band.veryVariable -> localized("mood.stability.band.veryVariable")
        MoodStability.Band.unknown -> localized("mood.stability.band.unknown")
    }

    /** "Steady over 30 days" */
    fun caption(`for`: MoodStability): String = localized("mood.stability.caption", bandLabel(`for`.band), `for`.days)
}

/** How steady the mood was, and how many entries that rests on. */
@Composable
fun MoodStabilitySection(stability: MoodStability?, entryCount: Int, windowLabel: String) {
    val cells = MoodStabilitySection.cells(stability, entryCount, windowLabel)
    if (cells.isNotEmpty()) HLStatGrid(cells, Modifier.testTag("mood.statistics"))
}
