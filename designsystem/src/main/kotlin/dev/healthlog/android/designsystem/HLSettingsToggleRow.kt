package dev.healthlog.android.designsystem

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.clearAndSetSemantics

/**
 * Title and switch on one line, the description over the full width beneath
 * both, like a footer in the system's settings. The caller owns the value and
 * may hold a change back. The whole row is one switch for a screen reader, with
 * title and description as its label, and here it also takes the tap.
 */
@Composable
fun HLSettingsToggleRow(
    title: String,
    description: String?,
    isOn: Boolean,
    onChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    /** A small spinner before the switch while the server takes the change. */
    isBusy: Boolean = false,
    isEnabled: Boolean = true,
    accessibilityID: String? = null,
) {
    val takesTaps = isEnabled && LocalIsEnabled.current
    val identified = if (accessibilityID != null) modifier.testTag(accessibilityID) else modifier
    Column(identified.toggle(isOn, takesTaps, onChange), verticalArrangement = Arrangement.spacedBy(HLSpace.xxs)) {
        CompositionLocalProvider(LocalIsLabel provides true) {
            HLRowLayout(
                title = title,
                configuration = HLRowConfiguration.toggle,
                trailing = {
                    Row(horizontalArrangement = Arrangement.spacedBy(HLSpace.md), verticalAlignment = Alignment.CenterVertically) {
                        if (isBusy) ProgressView(Modifier.clearAndSetSemantics {}, ControlSize.small)
                        ToggleTrack(isOn, takesTaps)
                    }
                },
            )
            if (description != null) Text(description, HLTextRole.rowSubtitle, Modifier.fillMaxWidth())
        }
    }
}
