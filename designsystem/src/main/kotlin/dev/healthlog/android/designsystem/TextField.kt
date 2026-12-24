package dev.healthlog.android.designsystem

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign

/**
 * `TextField(_:text:)`: the text alone, without a frame. The [prompt] stands in
 * the empty field and is also what the field is called. A sentence begins with a
 * capital, as in SwiftUI, unless [keyboardOptions] say something else.
 */
@Suppress("DEPRECATION") // The successor keeps the text itself; a SwiftUI field and every form here own it as a value.
@Composable
fun TextField(
    prompt: String,
    text: String,
    onChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    font: Font = LocalFont.current,
    foregroundStyle: Color = dev.healthlog.android.designsystem.foregroundStyle,
    /** `axis: .vertical`: the field grows with its text. */
    growsVertically: Boolean = false,
    /** `.lineLimit(2 ... 4)`: how many lines the empty field has, and how many it grows to before its text scrolls. */
    minLines: Int = 1,
    maxLines: Int = Int.MAX_VALUE,
    enabled: Boolean = true,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
    keyboardActions: KeyboardActions = KeyboardActions.Default,
    multilineTextAlignment: TextAlign = TextAlign.Start,
    visualTransformation: VisualTransformation = VisualTransformation.None,
) {
    BasicTextField(
        value = text,
        onValueChange = onChange,
        modifier = modifier.fillMaxWidth().semantics { if (prompt.isNotEmpty()) contentDescription = prompt },
        enabled = enabled && LocalIsEnabled.current,
        textStyle = font.textStyle(multilineTextAlignment).copy(color = foregroundStyle),
        keyboardOptions = keyboardOptions.capitalized(),
        keyboardActions = keyboardActions,
        singleLine = !growsVertically,
        minLines = if (growsVertically) minLines else 1,
        maxLines = if (growsVertically) maxLines else 1,
        visualTransformation = visualTransformation,
        cursorBrush = SolidColor(HLText.primary),
        decorationBox = { field ->
            // As wide as the field: a text at the trailing edge would otherwise end where a short field ends.
            Box(Modifier.fillMaxWidth(), Alignment.CenterStart, propagateMinConstraints = true) {
                if (text.isEmpty() && prompt.isNotEmpty()) {
                    Text(prompt, Modifier.fillMaxWidth(), font, SystemColor.placeholderText, lineLimit = if (growsVertically) null else 1, multilineTextAlignment = multilineTextAlignment)
                }
                field()
            }
        },
    )
}

/** `.textInputAutocapitalization` of a field that says nothing is `.sentences`. Only where words are typed, not numbers or addresses. */
internal fun KeyboardOptions.capitalized(): KeyboardOptions {
    val writesWords = keyboardType == KeyboardType.Unspecified || keyboardType == KeyboardType.Text
    if (!writesWords || capitalization != KeyboardCapitalization.Unspecified) return this
    return copy(capitalization = KeyboardCapitalization.Sentences, autoCorrectEnabled = autoCorrectEnabled)
}

/** `SecureField(_:text:)`: dots instead of letters, and nothing for the keyboard to learn from. */
@Suppress("DEPRECATION")
@Composable
fun SecureField(
    prompt: String,
    text: String,
    onChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    font: Font = LocalFont.current,
    foregroundStyle: Color = dev.healthlog.android.designsystem.foregroundStyle,
    enabled: Boolean = true,
    keyboardOptions: KeyboardOptions = KeyboardOptions(autoCorrectEnabled = false, keyboardType = KeyboardType.Password),
    keyboardActions: KeyboardActions = KeyboardActions.Default,
) = TextField(
    prompt, text, onChange, modifier, font, foregroundStyle,
    enabled = enabled, keyboardOptions = keyboardOptions, keyboardActions = keyboardActions, visualTransformation = PasswordVisualTransformation(),
)
