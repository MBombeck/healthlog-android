package dev.healthlog.android.designsystem

import android.view.WindowManager
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider

/** One answer of an [Alert]. */
class AlertButton(val title: String, val role: ButtonRole? = null, val identifier: String? = null, val enabled: Boolean = true, val action: () -> Unit = {})

/**
 * `.alert(_:isPresented:actions:message:)`: a card in the middle of the screen,
 * title and message at the leading edge, the answers as capsules, side by side
 * while their words fit. Every answer closes it; going back is the answer with
 * the role cancel.
 */
@Composable
fun Alert(title: String, isPresented: Boolean, onDismiss: () -> Unit, buttons: List<AlertButton>, message: String? = null, field: (@Composable () -> Unit)? = null) {
    if (!isPresented) return
    val cancel = {
        onDismiss()
        buttons.firstOrNull { it.role == ButtonRole.cancel }?.action?.invoke()
        Unit
    }
    SteadyDialog(onDismissRequest = cancel, properties = DialogProperties(dismissOnClickOutside = false, usePlatformDefaultWidth = false)) {
        val window = (LocalView.current.parent as? DialogWindowProvider)?.window
        SideEffect {
            window?.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
            window?.setDimAmount(if (HLAppearance.colorScheme == ColorScheme.dark) 0.48f else 0.2f)
        }
        val shape = RoundedRectangle(34.dp)
        Column(
            Modifier
                .padding(HLSpace.xl)
                .widthIn(max = 320.dp)
                .fillMaxWidth()
                .clip(shape)
                .background(HLColor.surfaceElevated)
                .strokeBorder(HLColor.separator, 0.5.dp, shape)
                .padding(HLSpace.lg),
            verticalArrangement = Arrangement.spacedBy(HLSpace.lg),
        ) {
            Column(Modifier.padding(start = HLSpace.sm, top = HLSpace.sm, end = HLSpace.sm), verticalArrangement = Arrangement.spacedBy(HLSpace.xs)) {
                Text(title, Modifier.semantics { heading() }, Font.hlHeadline, SystemColor.label)
                if (message != null) Text(message, font = Font.hlSubhead, foregroundStyle = SystemColor.secondaryLabel)
            }
            // A text field among the actions stands above the answers.
            field?.invoke()
            HLTileActionRow {
                // The way out stands first in the row and the answer last, where the thumb is.
                for (button in buttons.sortedBy { if (it.role == ButtonRole.cancel) 0 else 1 }) {
                    AlertCapsule(button) {
                        onDismiss()
                        button.action()
                    }
                }
            }
        }
    }
}

@Composable
private fun AlertCapsule(button: AlertButton, action: () -> Unit) = Button(
    action,
    if (button.identifier != null) Modifier.testTag(button.identifier) else Modifier,
    button.enabled,
) {
    Box(
        Modifier.fillMaxWidth().background(SystemColor.tertiarySystemFill, Capsule).heightIn(min = 48.dp).padding(horizontal = HLSpace.lg, vertical = HLSpace.sm),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            button.title,
            font = if (button.role == ButtonRole.cancel) Font.hlBody else Font.hlHeadline,
            foregroundStyle = if (button.role == ButtonRole.destructive) SystemColor.systemRed else SystemColor.label,
            multilineTextAlignment = TextAlign.Center,
        )
    }
}
