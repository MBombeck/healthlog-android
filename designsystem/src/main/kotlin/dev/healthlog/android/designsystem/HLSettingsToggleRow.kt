package dev.healthlog.android.designsystem

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.semantics

/**
 * Title and switch on one line, the description over the full width beneath
 * both, like a footer in the system's settings. The caller owns the value and
 * may hold a change back.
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
    Column(modifier.semantics(mergeDescendants = true) {}, verticalArrangement = Arrangement.spacedBy(HLSpace.xxs)) {
        HLRowLayout(
            title = title,
            configuration = HLRowConfiguration.toggle,
            trailing = {
                Row(horizontalArrangement = Arrangement.spacedBy(HLSpace.md), verticalAlignment = Alignment.CenterVertically) {
                    if (isBusy) ProgressView(Modifier.clearAndSetSemantics {}, ControlSize.small)
                    Toggle(isOn, onChange, if (accessibilityID != null) Modifier.testTag(accessibilityID) else Modifier, isEnabled)
                }
            },
        )
        if (description != null) Text(description, HLTextRole.rowSubtitle, Modifier.fillMaxWidth())
    }
}
