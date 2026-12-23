package dev.healthlog.android.designsystem

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.autofill.ContentType
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.contentType
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType

object HLTextField {
    /** An address, the account password, a new one, a code or name typed as it is, or free text. */
    enum class Kind { email, password, newPassword, plain, text }

    /** The surface under the field. */
    val plate: Color get() = HLSurface.tertiary

    /** Whether a kind starts sentences with a capital and corrects words. */
    fun writesProse(kind: Kind): Boolean = kind == Kind.text
}

/** A labelled text field on a tinted plate, for sign-in and sign-up forms. The kind sets the keyboard and what a password manager offers. */
@Composable
fun HLTextField(
    title: String,
    text: String,
    onChange: (String) -> Unit,
    kind: HLTextField.Kind,
    modifier: Modifier = Modifier,
    imeAction: ImeAction = ImeAction.Default,
    keyboardActions: KeyboardActions = KeyboardActions.Default,
) {
    Column(verticalArrangement = Arrangement.spacedBy(HLSpace.xs)) {
        Text(title, HLTextRole.rowSubtitle)
        val field = Modifier.hlFieldPlate().then(modifier).semantics {
            contentDescription = title
            when (kind) {
                HLTextField.Kind.email -> contentType = ContentType.EmailAddress
                HLTextField.Kind.password -> contentType = ContentType.Password
                HLTextField.Kind.newPassword -> contentType = ContentType.NewPassword
                HLTextField.Kind.plain, HLTextField.Kind.text -> Unit
            }
        }
        val options = KeyboardOptions(
            capitalization = if (HLTextField.writesProse(kind)) KeyboardCapitalization.Sentences else KeyboardCapitalization.None,
            autoCorrectEnabled = HLTextField.writesProse(kind),
            keyboardType = when (kind) {
                HLTextField.Kind.email -> KeyboardType.Email
                HLTextField.Kind.password, HLTextField.Kind.newPassword -> KeyboardType.Password
                HLTextField.Kind.plain, HLTextField.Kind.text -> KeyboardType.Text
            },
            imeAction = imeAction,
        )
        when (kind) {
            HLTextField.Kind.password, HLTextField.Kind.newPassword ->
                SecureField("", text, onChange, field, Font.hlHeadline, HLText.primary, keyboardOptions = options, keyboardActions = keyboardActions)
            else -> TextField(
                "", text, onChange, field, Font.hlHeadline, HLText.primary,
                growsVertically = kind == HLTextField.Kind.text, keyboardOptions = options, keyboardActions = keyboardActions,
            )
        }
    }
}

/** `.hlFieldPlate()`: the recessed surface under a field that stands in a card, not in a form row. */
fun Modifier.hlFieldPlate(): Modifier = clip(RoundedRectangle(HLRadius.sm)).background(HLTextField.plate).padding(HLSpace.md)
