package dev.healthlog.android.app

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.platform.LocalWindowInfo
import dev.healthlog.android.designsystem.OnChange
import dev.healthlog.android.designsystem.Sheet
import dev.healthlog.android.screens.settings.AIConsentSheet
import dev.healthlog.android.stores.AIConsentAcceptOutcome
import dev.healthlog.android.stores.AIConsentRequest
import dev.healthlog.android.stores.AppContainer
import dev.healthlog.android.stores.acceptAIConsent
import dev.healthlog.android.stores.recordAcceptedAIConsent
import dev.healthlog.android.stores.reconcileAIConsentWithServer
import dev.healthlog.android.util.Task
import kotlinx.coroutines.flow.first

/**
 * Asks for the consent to an AI over whatever page is open: once by itself,
 * when the server has one, nobody has answered yet and a page that shows its
 * text was opened, and each time someone asks for it in the settings.
 */
@Composable
internal fun AIConsentHost(container: AppContainer) {
    val consent = container.aiConsentStore
    val providers = container.aiProviderStore
    var pending by remember { mutableStateOf<AIConsentRequest?>(null) }
    val window = LocalWindowInfo.current

    suspend fun ask(honourDecline: Boolean) {
        fun request() = AIConsentRequest.pending(providers.config, consent, honourDecline, standing = container.aiCapabilityGate.standingConsent)
        if (pending != null || request() == null) return
        // Another sheet or a menu is open: it comes first.
        snapshotFlow { window.isWindowFocused }.first { it }
        if (pending == null) pending = request()
    }

    LaunchedEffect(container) { if (providers.config == null) providers.load() }
    LaunchedEffect(providers.config, container.aiCapabilityGate.standingConsent, consent.hasAIPage) {
        container.reconcileAIConsentWithServer()
        ask(honourDecline = true)
    }
    OnChange(consent.explicitPromptToken) { _, _ ->
        if (providers.config == null) providers.load()
        ask(honourDecline = false)
    }
    Sheet(pending, onDismiss = { pending = null }) { request ->
        AIConsentSheet(
            request.recipients,
            onAccept = {
                if (container.acceptAIConsent(request) != AIConsentAcceptOutcome.noProvider) {
                    pending = null
                    Task { container.recordAcceptedAIConsent() }
                }
            },
            onDecline = {
                if (request.serverManaged) consent.declineServerManaged() else consent.decline(`for` = request.provider)
                pending = null
            },
        )
    }
}

// inlined: evaluateConsentGate, waitForClearStage, reconcileConsentWithServer, requestExplicitConsentPrompt, presentExplicitConsentIfNeeded, stageWait, onStage, ShellQuestionStage, ShellPresentationStage: `ask`, which waits until no other window has the focus
// inlined: AIConsentRequest, pending, id, provider, serverManaged, recipients: AppContainer+AIConsentGate.kt in :data
// omitted: showsRelayQuestion, evaluateRelayQuestion, sheetGate: there is no relay here
