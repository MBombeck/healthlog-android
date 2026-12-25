package dev.healthlog.android.screens.measure

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import dev.healthlog.android.designsystem.HLColor
import dev.healthlog.android.designsystem.HLRow
import dev.healthlog.android.designsystem.HLRowAccessory
import dev.healthlog.android.designsystem.HLRowButton
import dev.healthlog.android.designsystem.HLRowGlyph
import dev.healthlog.android.designsystem.HLSpace
import dev.healthlog.android.designsystem.HLTextRole
import dev.healthlog.android.designsystem.Label
import dev.healthlog.android.designsystem.Text
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.designsystem.font
import dev.healthlog.android.models.Measurement
import dev.healthlog.android.models.MetricKind
import dev.healthlog.android.models.UnitPreferences
import dev.healthlog.android.models.descriptor
import dev.healthlog.android.models.displayName

/** The kinds a person logs by hand, each with its last reading, and a check at the one the form is on. One tap instead of a menu. */
@Composable
internal fun MeasureRecentKindRows(kinds: List<MetricKind>, lastReadings: Map<MetricKind, Measurement>, selection: MetricKind, units: UnitPreferences, onSelect: (MetricKind) -> Unit) {
    for (kind in kinds) {
        key(kind) {
            val isChosen = kind == selection
            HLRowButton({ onSelect(kind) }, Modifier.testTag("measure-sheet.recent-row.${kind.rawValue}").semantics { if (isChosen) selected = true }) {
                HLRow(
                    kind.displayName,
                    value = lastReadings[kind]?.let { MeasureEntryWording.valueText(it.value, kind, units) },
                    accessory = if (isChosen) HLRowAccessory.Symbol("checkmark") else HLRowAccessory.None,
                ) { HLRowGlyph(kind.descriptor.sfSymbol) }
            }
        }
    }
}

/** "Zuletzt 72,4 kg, gestern", and a calm question when the typed value is far from it. It never keeps anybody from saving. */
@Composable
internal fun MeasureLastValueLine(reading: Measurement, deviates: Boolean, units: UnitPreferences) =
    Column(Modifier.fillMaxWidth().semantics(mergeDescendants = true) {}, Arrangement.spacedBy(HLSpace.xxs)) {
        Text(MeasureEntryWording.lastValue(reading, units), HLTextRole.note, Modifier.testTag("measure-sheet.last-value"))
        if (deviates) {
            Label(
                localizedString("measure.lastValueDeviates"), "exclamationmark.triangle", Modifier.testTag("measure-sheet.last-value.deviates"),
                HLTextRole.rowStatus.font, HLColor.statusWarn,
            )
        }
    }
