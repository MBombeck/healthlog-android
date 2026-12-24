package dev.healthlog.android.designsystem

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.wrapContentHeight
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
import androidx.compose.ui.unit.dp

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
                SecureField("", text, onChange, field, HLTextRole.fieldText.font, HLTextRole.fieldText.color, keyboardOptions = options, keyboardActions = keyboardActions)
            else -> TextField(
                "", text, onChange, field, HLTextRole.fieldText.font, HLTextRole.fieldText.color,
                growsVertically = kind == HLTextField.Kind.text, keyboardOptions = options, keyboardActions = keyboardActions,
            )
        }
    }
}

/** `.hlFieldPlate()`: the recessed surface under a field that stands in a card, not in a form row. What is typed takes [HLTextRole.fieldText]. */
fun Modifier.hlFieldPlate(): Modifier = hlInsetPanel()

/** `.hlInsetPanel()`: a part inside a card that belongs together, on the surface, with the room and the corner of a field's plate; never a second card. */
fun Modifier.hlInsetPanel(): Modifier = clip(RoundedRectangle(HLRadius.sm)).background(HLTextField.plate).padding(HLSpace.md)

/**
 * `.textFieldStyle(.roundedBorder)`: the frame of the system, which no other
 * field of the app has. Measured on a `UITextField` of that style: 34 high,
 * more only for a larger text, corners of 5, the text 7 from the side, a line
 * of half a point. A `testTag` stands before it, the frame belongs to the field.
 */
fun Modifier.hlRoundedBorder(): Modifier = semantics(mergeDescendants = true) {}
    // The frame is the control, for a finger and for TalkBack, not the line of text in it.
    .background(RoundedBorderField.fill, RoundedRectangle(5.dp))
    .strokeBorder({ RoundedBorderField.line }, 0.5.dp, RoundedRectangle(5.dp))
    .heightIn(min = 34.dp)
    .wrapContentHeight()
    .padding(horizontal = 7.dp, vertical = 3.5.dp)

/** Measured in the light. In the dark the system turns both around; nobody has measured that yet. */
private object RoundedBorderField {
    val fill: Color get() = SystemColor.systemBackground
    val line: Color get() = SystemColor.label.opacity(0.2)
}
