package dev.healthlog.android.screens.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.key
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import dev.healthlog.android.designsystem.Button
import dev.healthlog.android.designsystem.ControlSize
import dev.healthlog.android.designsystem.Font
import dev.healthlog.android.designsystem.HLAccent
import dev.healthlog.android.designsystem.HLBadge
import dev.healthlog.android.designsystem.HLCard
import dev.healthlog.android.designsystem.HLCardLayout
import dev.healthlog.android.designsystem.HLColor
import dev.healthlog.android.designsystem.HLDeleteAction
import dev.healthlog.android.designsystem.HLDeleteButton
import dev.healthlog.android.designsystem.HLIconSize
import dev.healthlog.android.designsystem.HLIdentifierText
import dev.healthlog.android.designsystem.HLRow
import dev.healthlog.android.designsystem.HLSettingsIconChip
import dev.healthlog.android.designsystem.HLSettingsStatRow
import dev.healthlog.android.designsystem.HLSettingsToggleRow
import dev.healthlog.android.designsystem.HLSheetAction
import dev.healthlog.android.designsystem.HLSpace
import dev.healthlog.android.designsystem.HLText
import dev.healthlog.android.designsystem.HLTextRole
import dev.healthlog.android.designsystem.Image
import dev.healthlog.android.designsystem.ProgressView
import dev.healthlog.android.designsystem.Text
import dev.healthlog.android.designsystem.font
import dev.healthlog.android.designsystem.hlPressable
import dev.healthlog.android.designsystem.iconTint
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.designsystem.opacity
import dev.healthlog.android.models.AIProvider
import dev.healthlog.android.services.AIConsentStore
import dev.healthlog.android.stores.AIProviderStore
import dev.healthlog.android.stores.AppContainer
import kotlinx.coroutines.delay

/** The provider the server uses for this account: how it stands, which one, its key, and the consent. The page puts [saveAction] into its bar. */
object AIProviderSection {
    const val configuredBadgeIdentifier = "aiProvider.status.configured"
    const val missingKeyBadgeIdentifier = "aiProvider.status.missingKey"
    const val savedBadgeIdentifier = "aiProvider.status.saved"
    const val keyPreviewIdentifier = "aiProvider.keyPreview"
    const val providerKeyFieldIdentifier = "aiProvider.field.apiKey"
    const val localKeyFieldIdentifier = "aiProvider.field.localKey"
    const val baseURLFieldIdentifier = "aiProvider.field.baseURL"
    const val modelFieldIdentifier = "aiProvider.field.model"
    const val saveButtonIdentifier = "aiProvider.saveButton"
    const val consentToggleIdentifier = "aiProvider.consentToggle"

    /** The page stays after a save, so the person sees the state change. */
    fun saveAction(store: AIProviderStore): HLSheetAction = if (store.usesProviderOpaqueAIConsent) {
        HLSheetAction.none
    } else {
        HLSheetAction.save(isEnabled = store.hasUnsavedChanges && !store.isSaving) {
            store.save()
            false
        }
    }
}

/** The cards of the section, one under the other on the page around it. */
@Composable
fun AIProviderSection(container: AppContainer) {
    val store = container.aiProviderStore
    LaunchedEffect(Unit) { store.load() }
    LaunchedEffect(store.didJustSave) {
        if (store.didJustSave) {
            delay(2_500)
            store.acknowledgeSaved()
        }
    }
    StatusCard(store)
    if (!store.usesProviderOpaqueAIConsent) {
        ProviderPickerCard(store)
        if (store.draftProvider != AIProvider.unconfigured) ProviderDetailsCard(store)
    }
    val asked = store.serverProvider.takeIf { it != AIProvider.unconfigured } ?: container.aiConsentStore.activeGrantedProvider()
    if (asked != null) AIConsentToggleCard(asked, container.aiConsentStore)
    ChainCard(store)
    store.error?.let { error ->
        HLCard(localizedString("Error")) {
            Row(horizontalArrangement = Arrangement.spacedBy(HLSpace.md)) {
                Image("exclamationmark.octagon.fill", foregroundStyle = HLColor.statusBad)
                Text(error.userFacingDescription, Modifier.weight(1f), Font.hlCaption, HLText.primary)
            }
        }
    }
}

@Composable
private fun StatusCard(store: AIProviderStore) = HLCard(localizedString("Status"), trailing = { StatusBadge(store) }) {
    val isOpaque = store.usesProviderOpaqueAIConsent
    HLRow(
        if (isOpaque) localizedString("External AI") else store.serverProvider.label,
        leading = {
            HLSettingsIconChip(if (isOpaque) "server.rack" else store.serverProvider.iconName, if (isOpaque) HLColor.cyan else store.serverProvider.iconTint)
        },
    )
    store.serverKeyPreview?.let { HLSettingsStatRow(localizedString("Current key"), it, Modifier.testTag(AIProviderSection.keyPreviewIdentifier)) }
    Text(
        localizedString(
            when {
                isOpaque -> "Your server provides the assistant. No provider key is stored in this app."
                else -> when (store.serverProvider) {
                    AIProvider.unconfigured -> "Your server doesn't have an assistant provider set up yet. Configure one below, or ask your server's operator to add one."
                    AIProvider.anthropic -> "Anthropic processes your insights. Your API key is stored encrypted on the server."
                    AIProvider.openai -> "OpenAI processes your insights. Your API key is stored encrypted on the server."
                    AIProvider.local -> "A local Ollama or LM Studio instance is in use. The server has to reach this URL."
                    AIProvider.openaiCompatible -> "Your server uses an OpenAI-compatible endpoint. It is configured on the server, not in this app."
                }
            },
        ),
        HLTextRole.rowSubtitle,
    )
}

@Composable
private fun StatusBadge(store: AIProviderStore) = when {
    store.didJustSave ->
        HLBadge(localizedString("aiprovider.badge.saved"), Modifier.testTag(AIProviderSection.savedBadgeIdentifier), icon = "checkmark", tone = HLBadge.Tone.success)
    store.isLoading || store.config == null -> ProgressView(controlSize = ControlSize.small)
    store.isServerFullyConfigured -> HLBadge(
        localizedString("aiprovider.badge.configured"), Modifier.testTag(AIProviderSection.configuredBadgeIdentifier), icon = "checkmark.seal.fill", tone = HLBadge.Tone.success,
    )
    store.serverProvider == AIProvider.unconfigured -> Unit
    else -> HLBadge(
        localizedString("Key missing"), Modifier.testTag(AIProviderSection.missingKeyBadgeIdentifier), icon = "exclamationmark.triangle.fill", tone = HLBadge.Tone.warning,
    )
}

@Composable
private fun ProviderPickerCard(store: AIProviderStore) = HLCard(localizedString("Select provider")) {
    for (provider in listOf(AIProvider.unconfigured) + AIProvider.configurableCases) {
        key(provider) {
            val isSelected = store.draftProvider == provider
            Button({ store.selectProvider(provider) }, Modifier.fillMaxWidth().testTag("aiProvider.row.${provider.rawValue}").semantics { selected = isSelected }, style = hlPressable()) {
                Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(HLSpace.md), Alignment.CenterVertically) {
                    HLSettingsIconChip(provider.iconName, provider.iconTint)
                    Column(Modifier.weight(1f), Arrangement.spacedBy(HLSpace.xxs)) {
                        Text(provider.label, HLTextRole.rowTitle)
                        Text(provider.subtitle, HLTextRole.rowSubtitle)
                    }
                    if (isSelected) {
                        Image(
                            "checkmark", Modifier.testTag("aiProvider.selectionMark.${provider.rawValue}").clearAndSetSemantics {}, Font.hlIcon(HLIconSize.rowAction), HLAccent.primary,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ProviderDetailsCard(store: AIProviderStore) = HLCard(store.draftProvider.label) {
    val isLocal = store.draftProvider == AIProvider.local
    if (isLocal) {
        PlateField(
            null, store.draftBaseUrl, { store.draftBaseUrl = it }, PlateKind.url, Modifier.testTag(AIProviderSection.baseURLFieldIdentifier),
            prompt = localizedString("aiprovider.baseUrl.placeholder"),
        )
    } else {
        CurrentKey(store)
    }
    PlateField(
        null, store.draftAPIKey, { store.draftAPIKey = it }, PlateKind.secret,
        Modifier.testTag(if (isLocal) AIProviderSection.localKeyFieldIdentifier else AIProviderSection.providerKeyFieldIdentifier),
        prompt = localizedString(if (isLocal) "Local API key (optional)" else "New API key"),
    )
    PlateField(
        null, store.draftModel, { store.draftModel = it }, PlateKind.plain, Modifier.testTag(AIProviderSection.modelFieldIdentifier),
        prompt = localizedString("aiprovider.model.placeholder"),
    )
    when (store.draftProvider) {
        AIProvider.anthropic -> KeyHint(localizedString("aiprovider.anthropic.keyHint"), "console.anthropic.com/settings/keys")
        AIProvider.openai -> KeyHint(localizedString("aiprovider.openai.keyHint"), "platform.openai.com/api-keys")
        AIProvider.local -> Text(localizedString("aiprovider.local.help"), HLTextRole.footnote)
        AIProvider.unconfigured, AIProvider.openaiCompatible -> Unit
    }
}

/** The key that is stored, by its last digits, and the way to take it away. */
@Composable
private fun CurrentKey(store: AIProviderStore) {
    val preview = store.serverKeyPreview?.takeIf { store.serverProvider == store.draftProvider } ?: return
    HLSettingsStatRow(localizedString("Current key"), preview)
    HLDeleteButton(
        HLDeleteButton.Form.row, HLDeleteAction.confirmed(localizedString("Remove this key?")) { store.clearAPIKey() }, title = localizedString("Remove"), enabled = !store.isSaving,
    )
}

@Composable
private fun KeyHint(sentence: String, address: String) = Column(verticalArrangement = Arrangement.spacedBy(HLSpace.xxs)) {
    Text(sentence, HLTextRole.footnote)
    HLIdentifierText(address, style = Font.TextStyle.caption)
}

/** Who answers first, and what is left when it cannot. */
@Composable
private fun ChainCard(store: AIProviderStore) = HLCard(localizedString("Order")) {
    Column(verticalArrangement = Arrangement.spacedBy(HLSpace.md)) {
        ChainStep(
            1,
            when {
                store.usesProviderOpaqueAIConsent -> localizedString("External AI")
                store.serverProvider == AIProvider.unconfigured -> localizedString("No assistant provider active")
                else -> localizedString("Primary: %@", store.serverProvider.label)
            },
            isActive = store.isServerAIAvailable, tint = if (store.usesProviderOpaqueAIConsent) HLColor.cyan else store.serverProvider.iconTint,
        )
        Box(Modifier.width(stepBadgeSide).clearAndSetSemantics {}, Alignment.Center) { Image("arrow.down", font = Font.hlIcon(HLIconSize.sm), foregroundStyle = HLText.tertiary) }
        ChainStep(2, localizedString("aiprovider.fallback.label"), isActive = true, tint = HLText.secondary)
    }
}

private val stepBadgeSide = 28.dp

@Composable
private fun ChainStep(index: Int, label: String, isActive: Boolean, tint: Color) = Row(
    Modifier.semantics(mergeDescendants = true) {}, Arrangement.spacedBy(HLSpace.md), Alignment.CenterVertically,
) {
    Box(Modifier.size(stepBadgeSide).background(tint.opacity(if (isActive) 0.18 else 0.08), CircleShape), Alignment.Center) {
        Text("$index", font = Font.hlCaption.weight(Font.Weight.bold), foregroundStyle = if (isActive) tint else HLText.tertiary)
    }
    Text(label, Modifier.weight(1f), HLTextRole.rowTitle.font, if (isActive) HLText.primary else HLText.secondary)
}

/** On asks with the sheet, off takes the consent back at once. */
@Composable
private fun AIConsentToggleCard(provider: AIProvider, consentStore: AIConsentStore) = HLCard(footer = localizedString("aiConsent.toggle.footer"), layout = HLCardLayout.rows) {
    val isGranted = consentStore.hasConsent(`for` = provider)
    HLSettingsToggleRow(
        localizedString("Send data to your server"),
        localizedString(
            if (isGranted) "Consent granted — assistant insights and findings are active." else "Consent missing — assistant insights and findings are paused.",
        ),
        isGranted, { if (it) consentStore.requestExplicitPrompt() else consentStore.revoke(`for` = provider) }, accessibilityID = AIProviderSection.consentToggleIdentifier,
    )
}

// inlined: statusCard, statusBadge, statusFooter, providerPickerCard, providerCases, consentToggleProvider, providerDetailsCard, keyHint, providerDetailsFooter, cloudKeyField, localKeyField, baseURLField, modelOverrideField, chainCard, chainStep, chainArrow, errorCard, SecureField: the parts above
// inlined: didPerformInitialLoad: LaunchedEffect(Unit)
// inlined: apiKeyFieldIdentifier: providerKeyFieldIdentifier
// inlined: hlConfirmBar: SettingsAIScreen puts saveAction into its bar
// inlined: hlSecretEntry: PlateField
// inlined: HLLayout.cardGap 0 of 1: the cards stand on the page itself, which has this gap
// inlined: HLSpace.md 4 of 5: the arrow stands in the middle of the column of the numbers, with nothing beside it
