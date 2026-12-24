package dev.healthlog.android.screens.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.autofill.ContentType
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.contentType
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.input.PasswordVisualTransformation
import dev.healthlog.android.designsystem.ControlSize
import dev.healthlog.android.designsystem.Font
import dev.healthlog.android.designsystem.HLColor
import dev.healthlog.android.designsystem.HLSpace
import dev.healthlog.android.designsystem.HLText
import dev.healthlog.android.designsystem.HLTextRole
import dev.healthlog.android.designsystem.HlPullToRefresh
import dev.healthlog.android.designsystem.ProgressView
import dev.healthlog.android.designsystem.Text
import dev.healthlog.android.designsystem.TextField
import dev.healthlog.android.designsystem.hlFieldPlate

/**
 * `.hlRefresh(in:)` with `.sensoryFeedback(.success, trigger: refreshTick)`: a
 * pull on a page of the settings. One tick when it is through; the green check
 * stands for the sync of the health data, which has nothing to do with it.
 */
@Composable
internal fun SettingsRefresh(action: suspend () -> Unit, content: @Composable () -> Unit) {
    val haptics = LocalHapticFeedback.current
    HlPullToRefresh(
        {
            action()
            haptics.performHapticFeedback(HapticFeedbackType.Confirm)
        },
        syncState = null, content = content,
    )
}

/** What a field on a plate takes: the keyboard, what a password manager offers, and whether it can be read over a shoulder. */
internal enum class PlateKind { password, newPassword, code, plain }

/** A small label over a field on the tinted plate. Without a [label] of its own the field is spoken by [spoken]. */
@Composable
internal fun PlateField(
    label: String?,
    text: String,
    onChange: (String) -> Unit,
    kind: PlateKind,
    modifier: Modifier = Modifier,
    labelRole: HLTextRole = HLTextRole.rowSubtitle,
    spoken: String? = label,
    enabled: Boolean = true,
    keyboardActions: KeyboardActions = KeyboardActions.Default,
    prompt: String = "",
) = Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(HLSpace.xs)) {
    if (label != null) Text(label, labelRole)
    val isSecret = kind == PlateKind.password || kind == PlateKind.newPassword
    TextField(
        prompt, text, onChange,
        Modifier.hlFieldPlate().then(modifier).semantics {
            spoken?.let { contentDescription = it }
            when (kind) {
                PlateKind.password -> contentType = ContentType.Password
                PlateKind.newPassword -> contentType = ContentType.NewPassword
                PlateKind.code -> contentType = ContentType.SmsOtpCode
                PlateKind.plain -> Unit
            }
        },
        Font.hlBody, HLText.primary, enabled = enabled,
        keyboardOptions = KeyboardOptions(
            capitalization = KeyboardCapitalization.None,
            autoCorrectEnabled = false,
            keyboardType = when (kind) {
                PlateKind.password, PlateKind.newPassword -> KeyboardType.Password
                PlateKind.code -> KeyboardType.Number
                PlateKind.plain -> KeyboardType.Text
            },
        ),
        keyboardActions = keyboardActions,
        visualTransformation = if (isSecret) PasswordVisualTransformation() else VisualTransformation.None,
    )
}

/** `Text(error).font(.hlCaption).foregroundStyle(HLColor.statusBad)` under what went wrong. */
@Composable
internal fun RedLine(message: String, modifier: Modifier = Modifier, font: Font = Font.hlCaption) =
    Text(message, modifier.fillMaxWidth(), font, HLColor.statusBad)

/** `ProgressView().frame(maxWidth: .infinity)` */
@Composable
internal fun CenteredProgress(modifier: Modifier = Modifier, controlSize: ControlSize = ControlSize.regular) =
    Box(modifier.fillMaxWidth(), Alignment.Center) { ProgressView(controlSize = controlSize) }
