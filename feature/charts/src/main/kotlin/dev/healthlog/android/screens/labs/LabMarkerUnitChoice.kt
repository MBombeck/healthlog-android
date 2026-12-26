package dev.healthlog.android.screens.labs

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import dev.healthlog.android.designsystem.HLChip
import dev.healthlog.android.designsystem.HLFlowLayout
import dev.healthlog.android.designsystem.HLTextRole
import dev.healthlog.android.designsystem.Text
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.models.labs.BiomarkerDTO
import dev.healthlog.android.models.labs.BiomarkerUnitFactor
import dev.healthlog.android.models.labs.LabUnit

/**
 * The further units of a marker under the field for the printed one. A chip
 * fills the field; the reading is then sent in that unit and the server stores
 * it converted by the person's own factor, which the line under them states.
 * Nothing for a server that sends no such units.
 */
@Composable
fun LabMarkerUnitChoice(marker: BiomarkerDTO, printedUnit: String, onChange: (String) -> Unit) {
    val offered = BiomarkerUnitFactor.offered(marker)
    if (offered.isEmpty()) return
    val title = localizedString("labs.units.title")
    HLFlowLayout(Modifier.semantics { contentDescription = title }) {
        for (entry in offered) {
            HLChip(LabUnit.display(entry.unit), BiomarkerUnitFactor.same(printedUnit, entry.unit), Modifier.testTag("labs.add.markerUnit")) { onChange(entry.unit) }
        }
    }
    BiomarkerUnitFactor.match(printedUnit, offered)?.let { Text(it.line(markerUnit = marker.unit), HLTextRole.note) }
}
