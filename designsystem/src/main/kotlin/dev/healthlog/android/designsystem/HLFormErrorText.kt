package dev.healthlog.android.designsystem

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion

/** The error under a form section. The triangle says "error" to those who cannot tell the red from the grey hint it replaces. */
@Composable
fun HLFormErrorText(message: String, modifier: Modifier = Modifier, font: Font = LocalFont.current) {
    val spoken = localizedString("Error: %@", message)
    Label(message, "exclamationmark.triangle.fill", modifier.clearAndSetSemantics {
        contentDescription = spoken
        liveRegion = LiveRegionMode.Assertive
    }, font, HLColor.statusBad)
}
