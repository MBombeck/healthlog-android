package dev.healthlog.android.screens.insights.sub

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.semantics
import dev.healthlog.android.models.displayName
import dev.healthlog.android.designsystem.Font
import dev.healthlog.android.designsystem.HLCard
import dev.healthlog.android.designsystem.HLDateFormat
import dev.healthlog.android.designsystem.HLSourcesLink
import dev.healthlog.android.designsystem.HLSpace
import dev.healthlog.android.designsystem.HLText
import dev.healthlog.android.designsystem.HLTextRole
import dev.healthlog.android.designsystem.HLValueFormat
import dev.healthlog.android.designsystem.Image
import dev.healthlog.android.designsystem.Text
import dev.healthlog.android.designsystem.color
import dev.healthlog.android.designsystem.font
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.medicalsources.MedicalSourceTopic
import dev.healthlog.android.models.InsightsHealthStatusDTO
import dev.healthlog.android.models.ServerName
import dev.healthlog.android.screens.dashboard.tiles.color
import dev.healthlog.android.util.Calendar
import dev.healthlog.android.util.CalendarDate
import dev.healthlog.android.util.localized

/** Which values stand outside their usual range, and which have settled on another level. */
@Composable
fun InsightsHealthStatusCard(status: InsightsHealthStatusDTO?) {
    // Without a name a row would show a word of the server.
    val deviations = status?.deviations.orEmpty().mapNotNull { row -> ServerName.kind(row.type)?.displayName?.let { it to row } }
    val shifts = status?.shifts.orEmpty().mapNotNull { row -> ServerName.kind(row.metric)?.displayName?.let { it to row } }
    if (status?.hasContent != true || (deviations.isEmpty() && shifts.isEmpty())) return
    HLCard(localizedString("clinicalSignals.healthStatus.title"), Modifier.testTag("insights.clinicalSignals.healthStatus")) {
        Column(verticalArrangement = Arrangement.spacedBy(HLSpace.sm)) {
            for ((name, row) in deviations) {
                StatusRow(if (row.isAbove) "arrow.up" else "arrow.down", name, InsightsHealthStatusCard.deviationSubline(row), InsightsHealthStatusCard.format(row.value))
            }
            for ((name, row) in shifts) {
                StatusRow(if (row.isUp) "chart.line.uptrend.xyaxis" else "chart.line.downtrend.xyaxis", name, InsightsHealthStatusCard.shiftSubline(row))
            }
            HLSourcesLink(MedicalSourceTopic.HealthStatus)
        }
    }
}

/** `DeviationRow` and `ShiftRow`. */
@Composable
private fun StatusRow(symbol: String, name: String, subline: String, value: String? = null) = Row(
    Modifier.fillMaxWidth().semantics(mergeDescendants = true) {}, Arrangement.spacedBy(HLSpace.sm),
) {
    Image(symbol, Modifier.clearAndSetSemantics {}, HLTextRole.rowSubtitle.font, HLTextRole.rowSubtitle.color)
    Column(Modifier.weight(1f), Arrangement.spacedBy(HLSpace.xxs)) {
        Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(HLSpace.xs)) {
            Text(name, HLTextRole.rowTitle, Modifier.weight(1f).alignByBaseline())
            value?.let { Text(it, Modifier.alignByBaseline(), Font.hlSubhead.weight(Font.Weight.medium).monospacedDigit(), HLText.primary) }
        }
        Text(subline, HLTextRole.rowSubtitle)
    }
}

object InsightsHealthStatusCard {
    internal fun format(value: Double): String = HLValueFormat.number(value, fractionDigits = 0..1)

    fun bandTemplate(basis: String?): String = if (basis == "sameHours") "clinicalSignals.healthStatus.band.sameHours" else "clinicalSignals.healthStatus.band"

    fun deviationSubline(deviation: InsightsHealthStatusDTO.Deviation): String {
        val band = localized(bandTemplate(deviation.basis), format(deviation.low), format(deviation.high))
        return localized(if (deviation.isAbove) "clinicalSignals.healthStatus.deviation.above" else "clinicalSignals.healthStatus.deviation.below") + ", " + band
    }

    fun shiftSubline(shift: InsightsHealthStatusDTO.Shift): String {
        val date = CalendarDate.localDay(shift.breakDate, Calendar.current)?.let { HLDateFormat.dayMonth(it) } ?: shift.breakDate
        return localized(
            if (shift.isUp) "clinicalSignals.healthStatus.shift.up.levels %@ %@ %@" else "clinicalSignals.healthStatus.shift.down.levels %@ %@ %@",
            date, format(shift.beforeMean), format(shift.afterMean),
        )
    }
}

// inlined: DeviationRow, ShiftRow, name, subline: StatusRow
// inlined: DeviationRow, ShiftRow, HLSpace.sm 2 of 4, HLSpace.xxs 1 of 2, role rowSubtitle 3 of 4, role rowTitle 1 of 2: both kinds share one row
