package dev.healthlog.android.screens.charts

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.semantics
import dev.healthlog.android.designsystem.HLCard
import dev.healthlog.android.designsystem.HLEmptyNote
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.models.MetricKind

/** Stands where the chart will be, with one quiet line. One reading is "one more and the trend appears", not "no data". */
@Composable
fun InsufficientDataCard(kind: MetricKind, hasOnePoint: Boolean, modifier: Modifier = Modifier) {
    val line = when {
        // The readings are there already, nothing a person could enter would help.
        kind == MetricKind.unknown -> localizedString("This app version doesn't know this measurement yet")
        hasOnePoint -> localizedString("chart.insufficient.onePoint")
        else -> localizedString("No data yet")
    }
    HLCard(modifier = modifier.semantics(mergeDescendants = true) {}) { HLEmptyNote(line) }
}
