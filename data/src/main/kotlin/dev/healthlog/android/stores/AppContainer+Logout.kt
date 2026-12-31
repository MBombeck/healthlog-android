package dev.healthlog.android.stores

import dev.healthlog.android.models.MedicationReminderThresholds
import dev.healthlog.android.models.ServerFeatureKeys
import dev.healthlog.android.models.TreatmentSeriesCapability
import dev.healthlog.android.models.mentalhealth.QuestionnaireWordingCatalog
import dev.healthlog.android.repositories.ResolvedSlotsRoute
import dev.healthlog.android.services.CredentialHostBinding
import dev.healthlog.android.services.HLLog
import dev.healthlog.android.services.KeychainKey
import dev.healthlog.android.services.KeychainRead
import dev.healthlog.android.services.thresholdnudge.ThresholdNudgeDebounceStore
import dev.healthlog.android.util.AppEnvironment
import dev.healthlog.android.util.HLError
import dev.healthlog.android.util.KnownServerVersion
import dev.healthlog.android.util.SharedAccountPrefs
import dev.healthlog.android.util.URL
import dev.healthlog.android.util.nilIfEmpty
import dev.healthlog.android.util.tryOrNull
import dev.healthlog.android.util.url
import dev.healthlog.android.widgetshared.MedicationCapabilities
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext

/** Why the device forgets the account. */
enum class LogoutReason {
    userInitiated,

    /** The server ended the session. */
    tokenExpired,
    accountDeleted,
    switchServer,
    ;

    /** Then the unsent writes have nobody to go to. Otherwise they wait for the same account. */
    val clearsOutbox: Boolean
        get() = this == accountDeleted || this == switchServer

    /**
     * Whether the medication reminders leave this device. The one place that decides it: today they do, whatever
     * the reason.
     */
    val clearsReminders: Boolean
        get() = when (this) {
            userInitiated, tokenExpired, accountDeleted, switchServer -> true
        }

    /** The person did nothing and has to hear that the reminders pause. */
    val announcesSessionEnd: Boolean
        get() = this == tokenExpired
}

/** Everything that holds something of the account. A store that is missing here is a leak. */
val AppContainer.logoutClearables: List<LogoutClearable>
    get() = listOf(
        medicationsStore, medicationVisibilityStore, insightsTargetsStore, insightsStore, settingsStore, moduleGate, undoCoordinator,
        disclaimerAckStore, onboardingTourStore, mfaEnrollmentGateStore, syncStateStore, alreadyTakenNotice,
        allergiesStore, familyHistoryStore, illnessStore, vaccinationsStore, visitsStore, practitionersStore, seizuresStore, environmentStore, diabetesStore,
        moodStore, moodRelationsStore, moodTagCatalogStore, moodTagManagementStore, mentalHealthStore, cycleStore,
        setupStore, coachAboutMeStore,
        aiCapabilityGate, aiConsentStore, aiProviderStore, avatarStore, accountSecurityStore, sessionsStore, passkeyManagementStore, sourcePriorityStore,
        connectionStores, recordSearchStore, whoopIntegrationStore,
    ) + bodyData.logoutClearables + overview.logoutClearables

/**
 * The one wipe, whatever the reason. Nothing cuts it short: a refused token may
 * be found out by a load this very wipe ends, or by a page that goes away with
 * the session, and half a wipe leaves the rest of the account behind.
 */
suspend fun AppContainer.performFullLocalLogout(reason: LogoutReason) = withContext(NonCancellable) { wipeEverything(reason) }

private suspend fun AppContainer.wipeEverything(reason: LogoutReason) {
    // Nothing under way may write any more.
    authenticatedSessionRegistry.invalidate()
    overview.cancelDailyReload()
    healthSync?.sessionEnded()
    // The key to the health data belongs to the account. The same one gets it back with the next sign-in, another one never.
    if (reason.clearsOutbox) healthSync?.disconnect(tellsServer = reason == LogoutReason.switchServer)
    // Before the stores: a store that is asked again would paint the stored rows, and no load of the leaving account writes into one.
    endReadsAndPurgeCaches()
    // What the file may still hold of the emptied rows stays shut.
    tryOrNull { keychain.remove(KeychainKey.storedAnswersKey) } ?: HLLog.security.error("logout cache-key wipe failed, key may survive for the next session")
    overview.sweepReportFiles(all = true)
    api.purgeCachedResponses()
    if (reason.clearsOutbox) {
        outbox.clearAll()
        tryOrNull { keychain.remove(KeychainKey.lastSessionUserID) }
        // With the rows goes the key: the next account must not be able to open one that was left.
        if (tryOrNull { keychain.remove(KeychainKey.outboxPayloadKey) } == null) {
            HLLog.security.error("logout outbox cipher-key wipe failed, key may survive for the next session")
        }
    }
    unauthorizedRef.reset()
    bodyData.wipe(reason)
    overview.coachConversationStore.wipe()
    if (reason == LogoutReason.accountDeleted) {
        medicationVisibilityStore.wipeSelection()
        tryOrNull { keychain.remove(KeychainKey.localFilesKey) }
    }
    logoutClearables.forEach { it.clearOnLogout() }
    // The files someone exported and shared.
    ExportStore.removeFiles()
    // The doses noted on this device.
    resolvedDoseLedger.clear()
    externalTakeLog.clear()
    LowStockRunwayPrefStore.clearOnLogout()
    MoodReminderPrefStore.clearOnLogout()
    ThresholdNudgeDebounceStore.clearOnLogout()
    if (reason.clearsReminders) localReminders?.clear()
    if (reason.announcesSessionEnd) localReminders?.sayThatTheSessionEnded()
    SharedAccountPrefs.live.clear()
    appRouter.resetNavigationForSignOut()
}

suspend fun AppContainer.handleLocalLogout() = performFullLocalLogout(LogoutReason.switchServer)

/** Another server. The old session is gone completely before the address changes. */
suspend fun AppContainer.switchServer(to: URL) {
    if (!authStore.beginAuthenticationTransition()) return
    try {
        performFullLocalLogout(LogoutReason.switchServer)
        // No word to the server: it would go to the new one with the token of the old.
        tryOrNull { auth.invalidateAndWipeSessionCredentials() }
        for (key in listOf(KeychainKey.deviceID, KeychainKey.lastSessionUserID)) tryOrNull { keychain.remove(key) }
        AppEnvironment.setCustomBaseURL(to, keychain = keychain)
        reloadEnvironment()
        authStore.returnToSignIn()
    } finally {
        authStore.finishAuthenticationTransition()
    }
}

/** The address step of the sign-in. Another server than before means that nothing of the old one may stay. */
suspend fun AppContainer.adoptServerAddressFromSignIn(url: URL) {
    val changesOrigin = !isServerOfSession(url)
    val holdsAccountState = environment.baseURL != null ||
        listOf(KeychainKey.authToken, KeychainKey.refreshToken, KeychainKey.userID).any { keychain.getString(it) != null }
    if (!changesOrigin || !holdsAccountState) {
        AppEnvironment.setCustomBaseURL(url, keychain = keychain)
        reloadEnvironment()
        return
    }
    switchServer(to = url)
    // Somebody else held the boundary: signing in now would go to the old address.
    if (CredentialHostBinding.origin(of = environment.baseURL) != CredentialHostBinding.origin(of = url)) {
        throw HLError.Unknown("server switch deferred")
    }
}

/**
 * Whether [typed] is the server the stored session belongs to. The app can be
 * without an address though the Keystore holds one, when it gave no answer at
 * the start. iOS 1.7 then takes the same address for another server and throws
 * the session and every unsent write away.
 */
private fun AppContainer.isServerOfSession(typed: URL): Boolean {
    val origin = CredentialHostBinding.origin(of = typed)
    environment.baseURL?.let { return CredentialHostBinding.origin(of = it) == origin }
    val address = keychain.readData(KeychainKey.serverURL)
    val binding = keychain.readData(KeychainKey.credentialHostFingerprint)
    // Not "no address" but "no answer": nothing is decided on that.
    if (address is KeychainRead.Unavailable || binding is KeychainRead.Unavailable) throw HLError.Unknown("stored server address not readable")
    if (address is KeychainRead.Found) return CredentialHostBinding.origin(of = address.data.utf8().nilIfEmpty?.let { url(it) }) == origin
    return binding is KeychainRead.Found && binding.data.utf8() == CredentialHostBinding.fingerprint(of = typed)
}

/** From `AppContainer+HealthKitLifecycle.swift`: everything learned about the last server is forgotten. */
suspend fun AppContainer.reloadEnvironment() {
    val resolved = AppEnvironment.resolve(keychain = keychain)
    medicationSlotGate.forget()
    MedicationCapabilities.forget(defaults)
    MedicationReminderThresholds.forget(defaults)
    ResolvedSlotsRoute.forget(defaults)
    ServerFeatureKeys.forget(defaults)
    capabilityFreshness.forget()
    KnownServerVersion.forget(defaults)
    TreatmentSeriesCapability.forget(defaults)
    QuestionnaireWordingCatalog.forget()
    adopt(resolved)
}

/**
 * Reads the address again that the Keystore could not give at the start. True
 * when there is nothing left to wait for. What was learned about the server
 * stays: it is the same one.
 */
suspend fun AppContainer.resolveSealedEnvironment(): Boolean {
    if (!environment.isAddressSealed) return true
    val resolved = AppEnvironment.resolve(keychain = keychain)
    if (resolved.isAddressSealed) return false
    adopt(resolved)
    return true
}

/** The environment in the three places that hold it. */
private suspend fun AppContainer.adopt(resolved: AppEnvironment) {
    environment = resolved
    backendAvailability.hasServerAddress = !resolved.lacksServerAddress
    api.setEnvironment(resolved)
}

// omitted: clearsLocalRepos, clearsLegacyStandaloneStore: iOS kept data without a server once; this app never did
// omitted: drainAuthenticatedSessionWork: work of the steps page, which comes with it; every other task carries a lease
// inlined: sessionEndedNoticeHook: localReminders says it
// inlined: wipeCoachChatOnLogout: the wipe of CoachConversationStore
// omitted: clearSkipRegister, forgetSensitiveHealthSwitches: the skipped rows and the switches of Apple Health
