package dev.healthlog.android.designsystem

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp

/**
 * The quiet strip above the lower edge that says what the sync does: a small
 * wheel or a sign, one line, and at most one way to act. The page that shows it
 * moves it in from below and out again.
 */
@Composable
fun HLSyncBanner(
    text: String,
    modifier: Modifier = Modifier,
    showsSpinner: Boolean = false,
    /** Left out while the wheel turns. With an [action] it stands in its button. */
    symbol: String? = null,
    actionLabel: String? = null,
    action: (() -> Unit)? = null,
    actionAccessibilityIdentifier: String? = null,
) = Row(
    modifier.fillMaxWidth().hlMaterialBackground().windowInsetsPadding(WindowInsets.navigationBars).padding(horizontal = HLSpace.xl, vertical = HLSpace.sm).semantics(mergeDescendants = true) {},
    Arrangement.spacedBy(HLSpace.sm),
    Alignment.CenterVertically,
) {
    if (showsSpinner) {
        ProgressView(controlSize = ControlSize.small)
    } else if (symbol != null && action == null) {
        Image(symbol, font = Font.system(14.dp, Font.Weight.semibold), foregroundStyle = HLText.secondary)
    }
    Text(text, HLTextRole.rowSubtitle, Modifier.weight(1f))
    if (action != null && actionLabel != null && symbol != null) {
        Button(action, if (actionAccessibilityIdentifier == null) Modifier else Modifier.testTag(actionAccessibilityIdentifier)) {
            Row(horizontalArrangement = Arrangement.spacedBy(HLSpace.xs), verticalAlignment = Alignment.CenterVertically) {
                Image(symbol, font = Font.system(14.dp, Font.Weight.semibold), foregroundStyle = HLAccent.userBrandTint)
                Text(actionLabel, font = Font.hlCaption.weight(Font.Weight.semibold), foregroundStyle = HLAccent.userBrandTint)
            }
        }
    }
}

// omitted: transition: the page that shows it, FirstLoginSyncBanner
