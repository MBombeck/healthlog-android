package dev.healthlog.android.screens.onboarding

import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import dev.healthlog.android.designsystem.AISourceCard
import dev.healthlog.android.designsystem.AISourceCardState
import dev.healthlog.android.designsystem.AISourceChoicePicker
import dev.healthlog.android.designsystem.AISourceOption
import dev.healthlog.android.designsystem.AISourceOptions
import dev.healthlog.android.designsystem.Font
import dev.healthlog.android.designsystem.HLSpace
import dev.healthlog.android.designsystem.HLText
import dev.healthlog.android.designsystem.Text
import dev.healthlog.android.designsystem.choiceSubtitle
import dev.healthlog.android.designsystem.choiceSymbol
import dev.healthlog.android.designsystem.choiceTitle
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.services.AIMode
import dev.healthlog.android.stores.AppContainer
import dev.healthlog.android.stores.resolvedAIProvider

object AISourceStep {
    /** Never a card that cannot be chosen. */
    fun shouldDefaultToOnline(providerConfigured: Boolean, options: List<AISourceOption>): Boolean =
        providerConfigured && options.any { it.mode == AIMode.online && it.isAvailable }

    /** What the page opens with: an earlier choice, then the assistant of the server, then none. */
    fun initialSelection(existing: AIMode, providerConfigured: Boolean, options: List<AISourceOption>): AIMode = when {
        existing != AIMode.none -> existing
        shouldDefaultToOnline(providerConfigured, options) -> AIMode.online
        else -> AIMode.none
    }
}

/**
 * Which assistant, if any. "None" counts at once. The two others need a consent
 * or a key, which belongs to the settings: here only the wish is kept, and the
 * page says where it goes on.
 */
@Composable
internal fun AISourceStep(
    container: AppContainer,
    onNext: () -> Unit,
    onSkip: () -> Unit,
) {
    val consent = container.aiConsentStore
    val options = remember { AISourceOptions.offered() }
    var selection by rememberSaveable {
        // On the first run nobody has asked the server yet; from the card the app knows its assistant.
        val providerConfigured = container.aiProviderStore.config?.isServerAIAvailable == true
        mutableStateOf(AISourceStep.initialSelection(consent.aiMode, providerConfigured, options))
    }
    // The way of a tap, so the page and what is kept say the same.
    LaunchedEffect(Unit) { if (selection != consent.aiMode) container.commit(selection) }
    SetupQuestionPage(
        icon = "sparkles",
        title = localizedString("Choose your assistant"),
        subtitle = localizedString("HealthLog can add findings and a coach. Pick how — privately on your device, online from your provider, or not at all. You can change this anytime in Settings."),
        name = "onboarding.aiSource",
        // On iOS the note is a part of the page like the cards, not one of the answers.
        spacing = HLSpace.xl,
        onContinue = {
            container.commit(selection)
            onNext()
        },
        onSkip = onSkip,
    ) {
        AISourceChoicePicker(
            options.map { it.card },
            selection = selection.rawValue,
            onSelect = { card ->
                selection = AIMode.entries.first { it.rawValue == card.id }
                container.commit(selection)
            },
        )
        when (selection) {
            AIMode.online -> FollowUpNote(localizedString("You'll finish connecting your online provider in Settings → Assistant after setup."))
            AIMode.byoKey -> FollowUpNote(localizedString("You'll add your API key in Settings → Assistant after setup."))
            AIMode.none, AIMode.onDevice -> Unit
        }
    }
}

/** The page has no room for the consent sheet, so nobody is asked here. */
private fun AppContainer.commit(mode: AIMode) {
    aiConsentStore.setMode(mode, activeProvider = resolvedAIProvider, requestOnlineConsent = false)
}

@Composable
private fun FollowUpNote(text: String) = Text(text, Modifier.padding(top = HLSpace.xs), Font.hlCaption, foregroundStyle = HLText.secondary)

private val AISourceOption.card: AISourceCard
    get() {
        val disabled = state as? AISourceCardState.DisabledWithReason
        return AISourceCard(id, mode.choiceSymbol, mode.choiceTitle, mode.choiceSubtitle, reason = disabled?.reason, recovery = disabled?.recovery?.actionTitle)
    }

// omitted: scenePhase, localLLMService: no assistant answers on the phone itself
// omitted: appeared, entranceOffset, cardAnimation: entrance in WelcomeStep.kt
// inlined: header, applyDefaultSelection, commit, onlineFollowUpNote, byoKeyFollowUpNote, offeredOptions: the page above
// inlined: onboarding.aiSource.continue, onboarding.aiSource.skip: SetupQuestionPage puts them together
// inlined: hlBottomBar, HLLayout.onboardingColumnWidth 0 of 1: SetupQuestionPage
