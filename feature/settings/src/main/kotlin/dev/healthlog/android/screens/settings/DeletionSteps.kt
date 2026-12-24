package dev.healthlog.android.screens.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.input.KeyboardCapitalization
import dev.healthlog.android.designsystem.Font
import dev.healthlog.android.designsystem.HLButton
import dev.healthlog.android.designsystem.HLButtonPair
import dev.healthlog.android.designsystem.HLCard
import dev.healthlog.android.designsystem.HLFormErrorText
import dev.healthlog.android.designsystem.HLLayout
import dev.healthlog.android.designsystem.HLRowIndicator
import dev.healthlog.android.designsystem.HLSpace
import dev.healthlog.android.designsystem.HLText
import dev.healthlog.android.designsystem.HLTextRole
import dev.healthlog.android.designsystem.SystemColor
import dev.healthlog.android.designsystem.Text
import dev.healthlog.android.designsystem.TextField
import dev.healthlog.android.designsystem.hlRoundedBorder
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.models.DeleteConfirmationPhrase

/*
 * The two sheets that delete for good, the account and all data, ask in the
 * same two steps. Swift writes them out twice.
 */

/** Read, agree; then type the word. The `@State` of both screens. */
internal class DeletionSteps {
    enum class Step { explain, typeConfirm }

    var step by mutableStateOf(Step.explain)
    var consentChecked by mutableStateOf(false)
    var typedConfirmation by mutableStateOf("")
    var isWorking by mutableStateOf(false)
    var error by mutableStateOf<String?>(null)

    /** The server wants a proof only the browser can give. */
    var stepUpWebURL by mutableStateOf<String?>(null)

    fun back() {
        error = null
        typedConfirmation = ""
        step = Step.explain
    }
}

@Composable
internal fun Bullet(text: String) = Row(horizontalArrangement = Arrangement.spacedBy(HLSpace.sm)) {
    Text("•", Modifier.alignByBaseline().clearAndSetSemantics {}, Font.hlBody, HLText.secondary)
    Text(text, Modifier.weight(1f).alignByBaseline(), Font.hlBody, HLText.primary)
}

@Composable
internal fun DeletionSteps.TypeConfirmStep(
    action: String, fieldIdentifier: String, actionIdentifier: String, perform: () -> Unit,
) = Column(verticalArrangement = Arrangement.spacedBy(HLLayout.cardGap)) {
    val required = localizedString("DELETE")
    Text(localizedString("Type %@ to confirm.", required), font = Font.hlBody, foregroundStyle = HLText.primary)
    TextField(
        required, typedConfirmation, { typedConfirmation = it }, Modifier.testTag(fieldIdentifier).hlRoundedBorder(), Font.hlBody, SystemColor.label,
        enabled = !isWorking, keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters, autoCorrectEnabled = false),
    )
    HLButtonPair(
        primary = {
            HLButton(
                action, Modifier.testTag(actionIdentifier), systemImage = "trash.fill", variant = HLButton.Variant.destructive, isLoading = isWorking,
                enabled = !isWorking && DeleteConfirmationPhrase.matches(typedConfirmation, required = required), action = perform,
            )
        },
        secondary = { HLButton(localizedString("Back"), variant = HLButton.Variant.secondary, enabled = !isWorking, action = ::back) },
    )
}

@Composable
internal fun StepUpInBrowserCard(title: String, body: String, button: String, identifier: String, open: () -> Unit) = HLCard(title) {
    Column(verticalArrangement = Arrangement.spacedBy(HLLayout.cardGap)) {
        Text(body, HLTextRole.factLabel)
        HLButton(button, Modifier.testTag(identifier), systemImage = HLRowIndicator.externalSymbol, variant = HLButton.Variant.primary, action = open)
    }
}

@Composable
internal fun DeletionError(message: String) = HLFormErrorText(message, font = Font.hlCaption)
