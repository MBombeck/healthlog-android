package dev.healthlog.android.designsystem

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization

/** `.searchable(text:prompt:)`: the field above a list. The system draws it on iOS. */
@Composable
fun HLSearchField(prompt: String, text: String, onChange: (String) -> Unit, modifier: Modifier = Modifier) {
    val focus = LocalFocusManager.current
    Row(
        Modifier.fillMaxWidth().background(SystemColor.tertiarySystemFill, Capsule).heightIn(min = HLHitTarget.minimum).padding(horizontal = HLSpace.md),
        Arrangement.spacedBy(HLSpace.sm),
        Alignment.CenterVertically,
    ) {
        Image("magnifyingglass", font = Font.hlBody, foregroundStyle = SystemColor.secondaryLabel)
        Box(Modifier.weight(1f)) {
            TextField(
                prompt, text, onChange, modifier, Font.hlBody, SystemColor.label,
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.None, autoCorrectEnabled = false, imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { focus.clearFocus() }),
            )
        }
        if (text.isNotEmpty()) HLIconButton("xmark.circle.fill", stringResource(R.string.search_clear)) { onChange("") }
    }
}
