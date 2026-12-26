package dev.healthlog.android.stores

import dev.healthlog.android.models.AIConsentStatus
import dev.healthlog.android.models.AIConsentTarget
import dev.healthlog.android.models.AIProvider
import dev.healthlog.android.models.AIProviderConfig
import dev.healthlog.android.models.AIStandingConsent
import dev.healthlog.android.models.AIUsageLevel
import dev.healthlog.android.repositories.AIConsentReceiptOutcome
import dev.healthlog.android.repositories.ConsentReceiptRepository
import dev.healthlog.android.repositories.DocumentAIConsentLease
import dev.healthlog.android.repositories.DocumentAIConsentLeaseProvider
import dev.healthlog.android.repositories.setAIUsage
import dev.healthlog.android.services.AIConsentStore
import dev.healthlog.android.services.AIMode
import dev.healthlog.android.services.HLLog
import dev.healthlog.android.services.KeychainKey
import dev.healthlog.android.services.KeychainStoring
import dev.healthlog.android.util.Task

/** Whom the sheet asks the consent for. From `AuthenticatedShell+AIConsent.swift`. */
data class AIConsentRequest(
    val provider: AIProvider,
    val serverManaged: Boolean = false,
    /** Who gets the data, by the names the server gives. */
    val recipients: List<String> = emptyList(),
) {
    val id: String
        get() = if (serverManaged) "__server_managed__" else provider.rawValue

    companion object {
        /**
         * Null when there is nothing to ask. [honourDecline] is false when the person asked for the sheet. By itself the
         * app asks once a page with the text of a model was open. iOS 1.8.0 asks right after the sign-in.
         */
        fun pending(config: AIProviderConfig?, consent: AIConsentStore, honourDecline: Boolean, standing: AIStandingConsent? = null): AIConsentRequest? {
            if (config == null || (honourDecline && (!consent.hasAIPage || standing?.verdict == AIConsentStatus.notNeeded))) return null
            val recipients = if (standing?.verdict == AIConsentStatus.needed) standing.recipientNames else emptyList()
            return when (val target = config.aiConsentTarget) {
                is AIConsentTarget.ProviderOpaque -> AIConsentRequest(AIProvider.unconfigured, serverManaged = true, recipients)
                    .takeUnless { consent.hasServerManagedConsent() || (honourDecline && consent.wasServerManagedDeclined()) }
                is AIConsentTarget.Provider -> AIConsentRequest(target.provider, recipients = recipients)
                    .takeUnless { consent.hasConsent(`for` = target.provider) || (honourDecline && consent.wasDeclined(`for` = target.provider)) }
                is AIConsentTarget.Unavailable -> null
            }
        }
    }
}

enum class AIConsentAcceptOutcome {
    granted,

    /** The phone could not store it, so it is not given. */
    notPersisted,
    noProvider,
}

val AppContainer.resolvedAIProvider: AIProvider
    get() = aiProviderStore.serverProvider
val AppContainer.aiMode: AIMode
    get() = aiConsentStore.aiMode
val AppContainer.aiOnlineIntentPending: Boolean
    get() = aiConsentStore.isOnlineIntentPending
val AppContainer.remoteAIEnabled: Boolean
    get() = aiConsentStore.isAnyProviderGranted()

internal fun hasRequiredServerAIConsent(config: AIProviderConfig, consentStore: AIConsentStore): Boolean = when (val target = config.aiConsentTarget) {
    is AIConsentTarget.Unavailable -> false
    is AIConsentTarget.ProviderOpaque -> consentStore.hasServerManagedConsent()
    is AIConsentTarget.Provider -> consentStore.hasConsent(`for` = target.provider)
}

/**
 * The person agreed that the server hands a document to the provider that is
 * set right now. A key of one's own does not count: these pages are read by the server.
 */
val AppContainer.documentExternalAIConsentGranted: Boolean
    get() = currentDocumentAIConsentLease(keychain, aiConsentStore, aiProviderStore) != null

/** Asked anew before every request, so a consent taken back, another provider and another account end one that is being prepared. */
internal fun AppContainer.makeDocumentAIConsentLeaseProvider(): DocumentAIConsentLeaseProvider =
    DocumentAIConsentLeaseProvider { currentDocumentAIConsentLease(keychain, aiConsentStore, aiProviderStore) }

internal fun currentDocumentAIConsentLease(keychain: KeychainStoring, consentStore: AIConsentStore, providerStore: AIProviderStore): DocumentAIConsentLease? {
    val owner = keychain.getString(KeychainKey.userID)?.ifEmpty { null } ?: return null
    val bearer = keychain.getString(KeychainKey.authToken)?.ifEmpty { null } ?: return null
    val config = providerStore.config ?: return null
    val scope = resolveDocumentAIConsentScope(
        config,
        hasServerManagedConsent = consentStore.hasServerManagedConsent(),
        hasConfiguredProviderConsent = config.resolvedProvider.let { it != AIProvider.unconfigured && consentStore.hasConsent(`for` = it) },
    ) ?: return null
    return DocumentAIConsentLease(ownerUserID = owner, bearerToken = bearer, scope = scope)
}

/** The consent for the server's own provider and the one for a provider of the account do not stand in for each other. */
internal fun resolveDocumentAIConsentScope(config: AIProviderConfig, hasServerManagedConsent: Boolean, hasConfiguredProviderConsent: Boolean): DocumentAIConsentLease.Scope? =
    when (val target = config.aiConsentTarget) {
        is AIConsentTarget.Unavailable -> null
        is AIConsentTarget.ProviderOpaque -> DocumentAIConsentLease.Scope.ServerManaged.takeIf { hasServerManagedConsent }
        is AIConsentTarget.Provider -> DocumentAIConsentLease.Scope.ServerProvider(target.provider.rawValue).takeIf { hasConfiguredProviderConsent }
    }

fun AppContainer.setAIMode(mode: AIMode) {
    val wasGranted = aiConsentStore.isAnyProviderGranted()
    aiConsentStore.setMode(mode, activeProvider = resolvedAIProvider)
    // The receipt on the server goes with the consent.
    if (wasGranted && !aiConsentStore.isAnyProviderGranted()) Task { makeConsentReceiptRepository().revokeAll() }
}

internal fun AppContainer.makeConsentReceiptRepository() = ConsentReceiptRepository(api)

/** The server says that the consent is missing: what this phone has is set aside, and it asks once. */
fun AppContainer.reconcileAIConsentWithServer(): Boolean {
    if (aiCapabilityGate.standingConsent?.verdict != AIConsentStatus.needed || !aiConsentStore.isAnyProviderGranted()) return false
    AIProvider.entries.filter { it != AIProvider.unconfigured }.forEach { aiConsentStore.revoke(`for` = it) }
    aiConsentStore.revokeServerManaged()
    aiConsentStore.setOnlineIntentPending(true)
    HLLog.security.info("AI consent: server reports consent needed; local grant set aside, asking once")
    return true
}

/** Gives the server its receipt for the "Accept" of just now. */
suspend fun AppContainer.recordAcceptedAIConsent(repository: ConsentReceiptRepository = makeConsentReceiptRepository()): AIConsentReceiptOutcome {
    if (!aiConsentStore.isAnyProviderGranted()) return AIConsentReceiptOutcome.noGrant
    val verdict = aiCapabilityGate.standingConsent?.verdict
    if (verdict == AIConsentStatus.notNeeded) return AIConsentReceiptOutcome.notNeeded
    if (verdict == AIConsentStatus.given) return AIConsentReceiptOutcome.alreadyOnFile
    val outcome = repository.recordAcceptedConsent(aiConsentArtefact(), checkExisting = verdict != AIConsentStatus.needed)
    if (outcome == AIConsentReceiptOutcome.recorded || outcome == AIConsentReceiptOutcome.needsExplicitConsent) moduleGate.load()
    return outcome
}

fun AppContainer.acceptAIConsent(request: AIConsentRequest): AIConsentAcceptOutcome {
    if (request.serverManaged) {
        aiConsentStore.grantServerManaged()
        return if (aiConsentStore.hasServerManagedConsent()) AIConsentAcceptOutcome.granted else AIConsentAcceptOutcome.notPersisted
    }
    val provider = resolvedAIProvider.takeIf { it != AIProvider.unconfigured } ?: request.provider
    if (provider == AIProvider.unconfigured) return AIConsentAcceptOutcome.noProvider
    aiConsentStore.grant(`for` = provider)
    return if (aiConsentStore.hasConsent(`for` = provider)) AIConsentAcceptOutcome.granted else AIConsentAcceptOutcome.notPersisted
}

/** What the person saw when they agreed. The server only keeps it. */
private fun AppContainer.aiConsentArtefact(): String {
    val granted = aiConsentStore.activeGrantedProvider()
    val provider = if (granted == null && aiConsentStore.hasServerManagedConsent()) "server_managed" else (granted ?: resolvedAIProvider).rawValue
    return """{"source":"android.AIConsentSheet","scope":"ai_full","provider":"$provider","appVersion":"${environment.appVersion}","build":"${environment.buildNumber}"}"""
}

/** `AIUsageCard.choose(_:in:)`: the level counts at once, and what it allows is asked anew. */
suspend fun AppContainer.chooseAIUsage(level: AIUsageLevel) {
    aiCapabilityGate.applyUsage(settingsRepo.setAIUsage(level))
    moduleGate.load()
}

// omitted: makeAIConsentGate, makeInsightsConsentGates, configureInsightsConsentAndPRBox: the start page and the insights
// omitted: byoKeyAIEnabled, aiBYOKeyIntentPending, makeBYOKeyEntryModel, BYOKeyStore, BYOLLMService, BYOKeyEntryModel: a key of one's own is used by the coach alone and comes with it
// omitted: onDeviceAIEnabled, onDeviceAIAvailability, onDeviceAICapable, LocalLLMService: no assistant answers on the phone itself, see OnDeviceHealthText
// inlined: revokeServerAIConsentReceiptIfGrantDropped: the last line of setAIMode
