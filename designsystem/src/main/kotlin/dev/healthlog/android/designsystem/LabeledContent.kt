package dev.healthlog.android.designsystem

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier

/** `LabeledContent { } label: { }` in a form: the label at the left, the content in the rest of the line. At the accessibility sizes it stands under the label. */
@Composable
fun LabeledContent(label: @Composable () -> Unit, modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    if (LocalDynamicTypeSize.current.isAccessibilitySize) {
        Column(modifier.fillMaxWidth(), Arrangement.spacedBy(HLSpace.xs)) {
            label()
            content()
        }
    } else {
        Row(modifier.fillMaxWidth(), Arrangement.spacedBy(HLSpace.sm), Alignment.CenterVertically) {
            label()
            Box(Modifier.weight(1f)) { content() }
        }
    }
}
