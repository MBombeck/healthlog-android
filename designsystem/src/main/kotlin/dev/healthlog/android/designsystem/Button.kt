package dev.healthlog.android.designsystem

import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.semantics.Role

/** `ButtonStyle`: what the label does while a finger is on it. The tap area stays where it is. */
fun interface ButtonStyle {
    @Suppress("ModifierFactoryExtensionFunction") // A style is a value that is passed on, it has no chain to extend.
    @Composable
    fun modifier(interactionSource: InteractionSource): Modifier
}

/** `.buttonStyle(.plain)`: the label dims a little under the finger. */
val PlainButtonStyle = ButtonStyle { interactionSource ->
    val isPressed by interactionSource.collectIsPressedAsState()
    Modifier.alpha(if (isPressed) UnmeasuredMotion.plainButtonOpacity else 1f)
}

/**
 * SwiftUI's `Button(action:label:)`, without any look of its own. The button is
 * as large as its label; Android takes taps up to 48 dp around it, so a control
 * that reaches past its drawing on iOS needs nothing here.
 *
 * It speaks as one, with every word of its label. [containsChildren] is
 * `.accessibilityElement(children: .contain)`: a card that has a label of its
 * own and buttons on it, whose parts stay elements of their own.
 */
@Composable
fun Button(
    action: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    style: ButtonStyle = PlainButtonStyle,
    containsChildren: Boolean = false,
    label: @Composable () -> Unit,
) {
    val interactionSource = remember { MutableInteractionSource() }
    val isEnabled = enabled && LocalIsEnabled.current
    Box(
        modifier
            .clickable(interactionSource, indication = null, enabled = isEnabled, role = Role.Button, onClick = action)
            .then(style.modifier(interactionSource)),
        contentAlignment = Alignment.Center,
        propagateMinConstraints = true,
    ) { CompositionLocalProvider(LocalIsEnabled provides isEnabled, LocalIsLabel provides !containsChildren, content = label) }
}
