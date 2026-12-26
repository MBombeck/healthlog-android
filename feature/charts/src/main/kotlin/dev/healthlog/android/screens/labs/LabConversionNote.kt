package dev.healthlog.android.screens.labs

import androidx.compose.runtime.Composable
import dev.healthlog.android.designsystem.HLTextRole
import dev.healthlog.android.designsystem.Text

/** The two lines of [LabConversion]. Nothing for a reading in the marker's own unit. */
@Composable
fun LabConversionNote(conversion: LabConversion) {
    for (line in conversion.lines) Text(line, HLTextRole.rowSubtitle)
}
