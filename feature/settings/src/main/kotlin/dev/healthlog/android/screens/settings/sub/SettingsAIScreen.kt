package dev.healthlog.android.screens.settings.sub

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.testTag
import dev.healthlog.android.designsystem.AISourceCard
import dev.healthlog.android.designsystem.AISourceChoicePicker
import dev.healthlog.android.designsystem.AISourceOptions
import dev.healthlog.android.designsystem.HLCard
import dev.healthlog.android.designsystem.HLCardLayout
import dev.healthlog.android.designsystem.HLNavigationPage
import dev.healthlog.android.designsystem.HLPage
import dev.healthlog.android.designsystem.HLSettingsActionRow
import dev.healthlog.android.designsystem.HlConfirmBar
import dev.healthlog.android.designsystem.choiceSubtitle
import dev.healthlog.android.designsystem.choiceSymbol
import dev.healthlog.android.designsystem.choiceTitle
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.designsystem.rememberPageStore
import dev.healthlog.android.models.AIProvider
import dev.healthlog.android.repositories.AICoachSettingsRepository
import dev.healthlog.android.screens.settings.AIProviderSection
import dev.healthlog.android.screens.settings.SettingsRefresh
import dev.healthlog.android.screens.settings.WebArea
import dev.healthlog.android.screens.settings.open
import dev.healthlog.android.services.AIMode
import dev.healthlog.android.stores.AppContainer
import dev.healthlog.android.stores.aiMode
import dev.healthlog.android.stores.aiOnlineIntentPending
import dev.healthlog.android.stores.chooseAIUsage
import dev.healthlog.android.stores.resolvedAIProvider
import dev.healthlog.android.stores.setAIMode

/** Whether there is an assistant, how much it may use, and who answers. */
@Composable
fun SettingsAIScreen(container: AppContainer, onBack: () -> Unit) {
    val providers = container.aiProviderStore
    val openURL = LocalUriHandler.current
    val reasoning = rememberPageStore("coachReasoning") { CoachReasoningSettingsModel(AICoachSettingsRepository(container.api)) }
    LaunchedEffect(Unit) { if (reasoning.state == null) reasoning.load() }
    // The choice of the setup waited for a provider. There is one now, so the sheet asks once.
    LaunchedEffect(Unit) { carryThroughOnlineIntent(container) }
    HLNavigationPage(
        onBack, title = localizedString("Assistant"),
        trailing = { HlConfirmBar(AIProviderSection.saveAction(providers), identifier = AIProviderSection.saveButtonIdentifier, hidesUntilChanged = true) },
    ) {
        SettingsRefresh({ providers.load() }) {
            HLPage {
                HLCard(localizedString("Assistant source")) { SourcePicker(container) }
                HLCard(layout = HLCardLayout.rows) {
                    HLSettingsActionRow(localizedString("Coach"), HLSettingsActionRow.Presents.external, Modifier.testTag("SettingsAIScreen.coach.row")) {
                        openURL.open(WebArea.settingsCoach, container.configuredServer)
                    }
                }
                if (reasoning.state != null) CoachReasoningAdvanced(reasoning)
                container.aiCapabilityGate.account?.usage?.let { usage -> AIUsageCard(usage) { container.chooseAIUsage(it) } }
                AIProviderSection(container)
            }
        }
    }
}

@Composable
private fun SourcePicker(container: AppContainer) {
    // A key of one's own does nothing until the coach is here, which is the one that would use it.
    val options = AISourceOptions.offered().map { it.mode }.filter { it != AIMode.byoKey }
    AISourceChoicePicker(
        options.map { AISourceCard(it.rawValue, it.choiceSymbol, it.choiceTitle, it.choiceSubtitle) }, selection = SettingsAIScreen.displayedMode(container).rawValue,
        { card -> SettingsAIScreen.pick(options.first { it.rawValue == card.id }, container) }, Modifier.fillMaxWidth(),
    )
}

object SettingsAIScreen {
    /** A choice that still waits for its consent is shown as chosen. */
    internal fun displayedMode(container: AppContainer): AIMode {
        val resolved = container.aiMode
        return if (resolved == AIMode.none && container.aiOnlineIntentPending) AIMode.online else resolved
    }

    internal fun pick(mode: AIMode, container: AppContainer) {
        container.setAIMode(mode)
        val asks = shouldRequestServerManagedConsent(
            isServerManagedAvailable = container.aiProviderStore.usesProviderOpaqueAIConsent, hasServerManagedConsent = container.aiConsentStore.hasServerManagedConsent(),
        )
        if (mode == AIMode.online && asks) container.aiConsentStore.requestExplicitPrompt()
    }

    fun shouldRequestServerManagedConsent(isServerManagedAvailable: Boolean, hasServerManagedConsent: Boolean): Boolean = isServerManagedAvailable && !hasServerManagedConsent
}

private fun carryThroughOnlineIntent(container: AppContainer) {
    val consent = container.aiConsentStore
    val providers = container.aiProviderStore
    if (SettingsAIScreen.displayedMode(container) != AIMode.online || !container.aiOnlineIntentPending || !providers.isServerAIAvailable) return
    if (providers.usesProviderOpaqueAIConsent) {
        if (!consent.hasServerManagedConsent()) consent.requestExplicitPrompt()
        return
    }
    val provider = container.resolvedAIProvider
    if (provider != AIProvider.unconfigured && !consent.hasConsent(`for` = provider) && !consent.wasDeclined(`for` = provider)) consent.requestExplicitPrompt()
}

// inlined: sourceCard, coachCard, displayedMode, handleModePick, carryThroughOnlineIntentIfNeeded, didCarryThroughOnlineIntent, offeredOptions: the parts above
// inlined: refresh, refreshTick, haptic, hlRefresh: SettingsRefresh
// inlined: hlConfirmBar: on iOS the section sets it, here the page that has the bar
// omitted: handleRecover, openAppleIntelligenceSettings, openAssistantSettings, onDeviceAvailability, localLLMService, scenePhase, showsOnDeviceRetiredNotice, ai_ondeviceretired_note, settings.ai.onDeviceRetired, hlText: no assistant answers on the phone itself
// omitted: byoKeyEntryModel, ensureBYOKeyEntryModel, BYOKeyEntryCard, BYOKeyEntryModel, makeBYOKeyEntryModel, aiBYOKeyIntentPending: a key of one's own is used by the coach alone and comes with it
// omitted: SettingsCoachScreen: the settings of the coach open in the browser until the coach is here
// omitted: role prose 0 of 1: the notice that the assistant on the phone is gone
