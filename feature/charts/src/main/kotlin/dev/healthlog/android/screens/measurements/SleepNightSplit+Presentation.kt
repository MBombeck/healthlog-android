package dev.healthlog.android.screens.measurements

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import dev.healthlog.android.designsystem.HLTextRole
import dev.healthlog.android.designsystem.Text
import dev.healthlog.android.models.SleepNightSplit
import dev.healthlog.android.screens.insights.SleepDurationFormat
import dev.healthlog.android.util.localized
import dev.healthlog.android.util.rounded

// A sleep row's headline is the day's whole sleep, the number the chart and the
// score show. On a day with naps one line names the parts as the server sent
// them; a day without has none: its total is its night.

/** "Night 7 h 10 min, naps 40 min", "Naps only", or null when the day had no naps. */
val SleepNightSplit.breakdownLine: String?
    get() {
        val napMinutes = napAsleepMinutes.rounded().toInt()
        if (!hasNaps || napMinutes <= 0) return null
        val main = mainAsleepMinutes?.rounded()?.toInt()?.takeIf { it > 0 } ?: return localized("sleep.split.napsOnly")
        return localized("sleep.split.nightAndNaps %@ %@", SleepDurationFormat.hoursMinutes(main), SleepDurationFormat.hoursMinutes(napMinutes))
    }

/** The caption under a sleep day, and nothing on a day without naps. */
@Composable
fun SleepSplitCaption(split: SleepNightSplit?) {
    split?.breakdownLine?.let { Text(it, HLTextRole.rowSubtitle, Modifier.semantics { contentDescription = it }) }
}
