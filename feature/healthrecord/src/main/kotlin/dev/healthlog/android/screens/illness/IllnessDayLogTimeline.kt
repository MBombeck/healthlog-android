package dev.healthlog.android.screens.illness

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import dev.healthlog.android.designsystem.ControlSize
import dev.healthlog.android.designsystem.HLButton
import dev.healthlog.android.designsystem.HLCard
import dev.healthlog.android.designsystem.HLCardLayout
import dev.healthlog.android.designsystem.HLCardStyle
import dev.healthlog.android.designsystem.HLRow
import dev.healthlog.android.designsystem.HLRowStatus
import dev.healthlog.android.designsystem.HLSpace
import dev.healthlog.android.designsystem.HLTextRole
import dev.healthlog.android.designsystem.HLValueFormat
import dev.healthlog.android.designsystem.Label
import dev.healthlog.android.designsystem.ProgressView
import dev.healthlog.android.designsystem.Text
import dev.healthlog.android.designsystem.color
import dev.healthlog.android.designsystem.font
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.models.MetricKind
import dev.healthlog.android.models.UnitPreferences
import dev.healthlog.android.models.displayValue
import dev.healthlog.android.models.illness.IllnessDayLogDTO
import dev.healthlog.android.models.unitLabel
import dev.healthlog.android.stores.IllnessDayLogTimelineState

/** Every logged day of an episode in one card, the newest first. */
@Composable
fun IllnessDayLogTimeline(state: IllnessDayLogTimelineState, units: UnitPreferences, retry: () -> Unit) {
    when (state) {
        IllnessDayLogTimelineState.Loading -> Row(horizontalArrangement = Arrangement.spacedBy(HLSpace.sm), verticalAlignment = Alignment.CenterVertically) {
            ProgressView(controlSize = ControlSize.small)
            Text(localizedString("illness.daylog.timeline.loading"), HLTextRole.emptyMessage)
        }
        IllnessDayLogTimelineState.Error -> HLCard(style = HLCardStyle.outline) {
            Column(verticalArrangement = Arrangement.spacedBy(HLSpace.sm)) {
                Label(
                    localizedString("illness.daylog.timeline.error"), "exclamationmark.triangle",
                    font = HLTextRole.emptyMessage.font, foregroundStyle = HLTextRole.emptyMessage.color,
                )
                HLButton(localizedString("illness.daylog.timeline.retry"), variant = HLButton.Variant.secondary, action = retry)
            }
        }
        // The button that logs today stands right above, and the page hides the whole section.
        IllnessDayLogTimelineState.Empty -> Unit
        is IllnessDayLogTimelineState.Loaded -> HLCard(layout = HLCardLayout.rows) {
            for (log in state.dayLogs) key(log.id) { IllnessDayLogRow(log, units) }
        }
    }
}

@Composable
fun IllnessDayLogRow(log: IllnessDayLogDTO, units: UnitPreferences, modifier: Modifier = Modifier) {
    val content = IllnessDayLogRowContent(log)
    HLRow(content.title, modifier, detail = content.detail, value = log.feverC?.let { feverLabel(it, units) }, status = content.impact?.let { HLRowStatus(it) })
}

/** Stored in °C, shown in the unit of the account. */
@Composable
private fun feverLabel(fever: Double, units: UnitPreferences): String {
    val value = HLValueFormat.number(units.displayValue(fever, MetricKind.bodyTemperature), fractionDigits = 0..1)
    return localizedString("illness.daylog.fever.value %@ %@", value, units.unitLabel(MetricKind.bodyTemperature))
}

// inlined: HLSpace.sm 2 of 3: the column around the cases, which has one element in each
