package dev.healthlog.android.screens.labs

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import dev.healthlog.android.designsystem.HLChoiceRow
import dev.healthlog.android.designsystem.HLForm
import dev.healthlog.android.designsystem.HLRowDetail
import dev.healthlog.android.designsystem.HLSearchField
import dev.healthlog.android.designsystem.Section
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.models.labs.BiomarkerDTO
import dev.healthlog.android.models.labs.LabUnit
import dev.healthlog.android.util.localized

/**
 * Every marker the person keeps, with a search, for one value read off a
 * report. The first row takes the link off again; the value then keeps the name
 * from the paper. A tap chooses and goes back.
 */
@Composable
fun LabScanMarkerPicker(
    markers: (matching: String) -> List<BiomarkerDTO>,
    selectedID: String?,
    /** False where the value cannot stand without a marker. */
    allowsNone: Boolean = true,
    choose: (BiomarkerDTO?) -> Unit,
) {
    var query by rememberSaveable { mutableStateOf("") }
    HLForm(Modifier.testTag("labs.scan.marker.picker")) {
        HLSearchField(localizedString("labs.scan.marker.search"), query, { query = it })
        Section {
            if (allowsNone) {
                HLChoiceRow(LabScanMarkerPicker.noneTitle, modifier = Modifier.testTag("labs.scan.marker.none"), isSelected = selectedID == null) { choose(null) }
            }
            for (marker in markers(query)) {
                key(marker.id) {
                    HLChoiceRow(
                        marker.name, HLRowDetail.text(LabPanelName.display(marker.panel), LabUnit.standalone(marker.unit)),
                        Modifier.testTag("labs.scan.marker.row"), isSelected = marker.id == selectedID,
                    ) { choose(marker) }
                }
            }
        }
    }
}

object LabScanMarkerPicker {
    val noneTitle: String get() = localized("labs.add.biomarker.none")
}

// inlined: dismiss: the one that chooses leaves the page, it stands on the stack of its sheet
// inlined: labs_add_biomarker_section: the head of the page in the sheet, named where it is pushed
