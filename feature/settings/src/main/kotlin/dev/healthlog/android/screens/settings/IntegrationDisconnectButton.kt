package dev.healthlog.android.screens.settings

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import dev.healthlog.android.designsystem.HLDeleteAction
import dev.healthlog.android.designsystem.HLDeleteButton
import dev.healthlog.android.designsystem.localizedString

object IntegrationDisconnectButton {
    const val defaultIdentifier = "integration.disconnect.button"
}

/** Ends the connection to a service. What it already brought stays. */
@Composable
fun IntegrationDisconnectButton(providerName: String, identifier: String = IntegrationDisconnectButton.defaultIdentifier, disconnect: suspend () -> Unit) = HLDeleteButton(
    HLDeleteButton.Form.page,
    HLDeleteAction.confirmed(
        localizedString("integration.disconnect.confirm.title %@", providerName), localizedString("integration.disconnect.confirm.message"),
        localizedString("integration.disconnect.confirm.action"), "xmark.circle", disconnect,
    ),
    Modifier.testTag(identifier), title = localizedString("Disconnect"),
)

// inlined: action: IntegrationDisconnectButton
