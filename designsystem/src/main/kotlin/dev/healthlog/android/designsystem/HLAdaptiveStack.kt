package dev.healthlog.android.designsystem

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp

object HLAdaptiveStack {
    val stackedSpacing: Dp = HLSpace.xs

    fun isStacked(at: DynamicTypeSize): Boolean = at.isAccessibilitySize
}

/**
 * A row that becomes a column at the accessibility sizes: a label and its
 * control side by side break every word there. [content] is told which of the
 * two it stands in; beside each other it has the scope of the row for its weights.
 */
@Composable
fun HLAdaptiveStack(modifier: Modifier = Modifier, spacing: Dp = HLSpace.sm, content: @Composable (row: RowScope?) -> Unit) {
    if (HLAdaptiveStack.isStacked(at = LocalDynamicTypeSize.current)) {
        Column(modifier.fillMaxWidth(), Arrangement.spacedBy(HLAdaptiveStack.stackedSpacing)) { content(null) }
    } else {
        Row(modifier.fillMaxWidth(), Arrangement.spacedBy(spacing), Alignment.CenterVertically) { content(this) }
    }
}
