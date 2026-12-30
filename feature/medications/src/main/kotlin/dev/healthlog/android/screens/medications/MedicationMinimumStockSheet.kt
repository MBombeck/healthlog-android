package dev.healthlog.android.screens.medications

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import dev.healthlog.android.designsystem.HLCard
import dev.healthlog.android.designsystem.HLFormErrorText
import dev.healthlog.android.designsystem.HLNumberEntry
import dev.healthlog.android.designsystem.HLNumberField
import dev.healthlog.android.designsystem.HLPage
import dev.healthlog.android.designsystem.HLSheetAction
import dev.healthlog.android.designsystem.HLSheetScaffold
import dev.healthlog.android.designsystem.HLSheetSize
import dev.healthlog.android.designsystem.HLUnit
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.util.HLError

/** The fewest doses the person wants to have at hand, in whole doses. An empty field takes the minimum away. */
@Composable
fun MedicationMinimumStockSheet(
    stored: Int?,
    /** The refusal, or null when it is saved or waits for the connection. */
    onSave: suspend (Int?) -> HLError?,
) {
    var doses by remember { mutableStateOf(stored?.toDouble()) }
    var entry by remember { mutableStateOf<HLNumberEntry.State>(HLNumberEntry.State.Empty) }
    var error by remember { mutableStateOf<HLError?>(null) }
    var isBusy by remember { mutableStateOf(false) }
    HLSheetScaffold(
        localizedString("med.inventory.minimum.title"),
        size = HLSheetSize.Standard,
        // An empty field is an answer, one that cannot be read is not.
        action = HLSheetAction.save(isEnabled = !isBusy && !entry.isRejected) {
            isBusy = true
            try {
                error = onSave(doses?.toInt())
                error == null
            } finally {
                isBusy = false
            }
        },
        isDirty = doses?.toInt() != stored,
    ) {
        HLPage {
            error?.let { HLFormErrorText(it.userFacingDescription, Modifier.testTag("med.inventory.minimum.error")) }
            HLCard {
                HLNumberField(
                    localizedString("med.inventory.minimum.label"),
                    doses,
                    { doses = it },
                    HLUnit.Plain,
                    Modifier.testTag("med.inventory.minimum.doses"),
                    onState = { entry = it },
                    range = 1.0..1000.0,
                    fractionDigits = 0..0,
                )
            }
        }
    }
}
