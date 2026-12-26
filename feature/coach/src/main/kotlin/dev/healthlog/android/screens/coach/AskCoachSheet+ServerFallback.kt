package dev.healthlog.android.screens.coach

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.semantics
import dev.healthlog.android.designsystem.Font
import dev.healthlog.android.designsystem.HLButton
import dev.healthlog.android.designsystem.HLEmptyState
import dev.healthlog.android.designsystem.HLPage
import dev.healthlog.android.designsystem.HLSheetAction
import dev.healthlog.android.designsystem.HLSheetScaffold
import dev.healthlog.android.designsystem.HLText
import dev.healthlog.android.designsystem.HlBottomBar
import dev.healthlog.android.designsystem.LocalSafeAreaInsets
import dev.healthlog.android.designsystem.Text
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.screens.settings.AIConsentSheet
import dev.healthlog.android.stores.AIConsentAcceptOutcome
import dev.healthlog.android.stores.AIConsentRequest
import dev.healthlog.android.stores.AppContainer
import dev.healthlog.android.stores.acceptAIConsent
import dev.healthlog.android.stores.recordAcceptedAIConsent
import dev.healthlog.android.util.Task

/** The question of consent, over the coach. Without a provider there is nothing to consent to: then the next step is to set one up. */
@Composable
internal fun CoachConsentSheet(container: AppContainer, onDone: () -> Unit, onNeedsProvider: () -> Unit) {
    val consent = container.aiConsentStore
    val request = AIConsentRequest.pending(container.aiProviderStore.config, consent, honourDecline = false, standing = container.aiCapabilityGate.standingConsent)
    AIConsentSheet(
        request?.recipients.orEmpty(),
        onAccept = {
            when {
                request == null -> onDone()
                container.acceptAIConsent(request) == AIConsentAcceptOutcome.noProvider -> onNeedsProvider()
                else -> {
                    onDone()
                    Task { container.recordAcceptedAIConsent() }
                }
            }
        },
        onDecline = {
            if (request != null) if (request.serverManaged) consent.declineServerManaged() else consent.decline(`for` = request.provider)
            onDone()
        },
    )
}

/** The one step forward stands in the bar: it leaves the coach for the settings of the assistant. */
@Composable
internal fun CoachProviderNeededSheet(onSetUp: () -> Unit) = HLSheetScaffold(
    localizedString("External AI"),
    action = HLSheetAction.confirm(localizedString("Set up a provider")) {
        onSetUp()
        true
    },
) {
    HLPage {
        Lockup("cloud", localizedString("A server provider is required"))
        Explanation(localizedString("The External AI coach answers through your server's AI provider — but none is configured yet. Set up a server provider (or your own key) to use it."))
    }
}

/** Stands in the place of the conversation until somebody agreed that the server asks its provider. */
@Composable
internal fun CoachSourceChoiceView(hasServerProvider: Boolean, onCommit: () -> Unit) {
    val top = LocalSafeAreaInsets.current.calculateTopPadding()
    HlBottomBar({
        HLButton(localizedString(if (hasServerProvider) "Consent and continue" else "Set up a provider"), Modifier.testTag("coach.source.commit"), action = onCommit)
    }) { barHeight ->
        CompositionLocalProvider(LocalSafeAreaInsets provides PaddingValues(top = top, bottom = barHeight)) {
            HLPage {
                Lockup("sparkles", localizedString(if (hasServerProvider) "Coach via your server" else "A server provider is required"))
                Explanation(
                    localizedString(
                        if (hasServerProvider) {
                            "Your iPhone has no on-device Coach. Your configured server provider can answer instead — your values leave the device for this. Consent once to use the Coach."
                        } else {
                            "Your iPhone has no on-device Coach, and no server AI provider is configured yet. Set up a provider (or your own key) to use the Coach."
                        },
                    ),
                )
            }
        }
    }
}

@Composable
private fun Lockup(icon: String, title: String) = HLEmptyState(icon, title, Modifier.semantics(mergeDescendants = true) {})

@Composable
private fun Explanation(text: String) = Text(text, Modifier.fillMaxWidth(), Font.hlBody, HLText.secondary)

// inlined: serverConsentSurface, heroLockup, heroTitle, primaryTitle, explanation, serverConsentExplanation, providerNeededExplanation, commitSelection: CoachSourceChoiceView
// omitted: onDeviceUnavailableSurface, onDeviceCapable, choiceOptions, serverChoiceExplanation, AISourceChoicePicker, t_choose_your_coach_9562, t_start_the_coach_5c21: no assistant answers on the phone itself, so there is no choice
// inlined: HLEmptyState 1 of 2, font hlBody 1 of 2: Lockup and Explanation draw both sheets
// inlined: HLLayout.cardGap 0 of 2, HLLayout.pageMargin 0 of 1: HLPage has both
