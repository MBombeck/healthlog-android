package dev.healthlog.android.designsystem

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.clearAndSetSemantics

/** A form field with its label above it, so a filled field still says what it holds. The field reads its own label. */
@Composable
fun HLFormField(label: String, modifier: Modifier = Modifier, field: @Composable () -> Unit) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(HLSpace.xxs)) {
        Text(label, HLTextRole.rowSubtitle, Modifier.clearAndSetSemantics {})
        field()
    }
}
