package dev.healthlog.android.screens.medications

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import dev.healthlog.android.designsystem.HLSpace
import dev.healthlog.android.designsystem.HLTextRole
import dev.healthlog.android.designsystem.Image
import dev.healthlog.android.designsystem.Text
import dev.healthlog.android.designsystem.color
import dev.healthlog.android.designsystem.font
import dev.healthlog.android.designsystem.localizedString

/** The note of a medication ("30 minutes before food") where a dose is logged, two lines at most. Its page shows it in full. */
@Composable
fun MedicationNoteLine(note: String, modifier: Modifier = Modifier) {
    val spoken = localizedString("med.note.accessibility %@", note)
    Row(modifier.fillMaxWidth().clearAndSetSemantics { contentDescription = spoken }, horizontalArrangement = Arrangement.spacedBy(HLSpace.xs)) {
        Image("text.bubble", Modifier.alignByBaseline(), HLTextRole.factLabel.font, HLTextRole.factLabel.color)
        Text(note, HLTextRole.factLabel, Modifier.alignByBaseline().weight(1f), lineLimit = 2)
    }
}
