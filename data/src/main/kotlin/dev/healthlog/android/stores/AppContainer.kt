package dev.healthlog.android.stores

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.healthlog.android.cache.CacheInvalidator
import dev.healthlog.android.cache.SWRCache
import dev.healthlog.android.cache.SWRCoordinator
import dev.healthlog.android.models.MetricKind
import dev.healthlog.android.models.SetupFeature
import dev.healthlog.android.repositories.AIProviderRepository
import dev.healthlog.android.repositories.AccountDataResetRepository
import dev.healthlog.android.repositories.AccountSecurityRepository
import dev.healthlog.android.repositories.AllergiesRepository
import dev.healthlog.android.repositories.AvatarRepository
import dev.healthlog.android.repositories.BloodPressureTimeOfDayRepository
import dev.healthlog.android.repositories.ChartContextRepository
import dev.healthlog.android.repositories.CoachAboutMeRepository
import dev.healthlog.android.repositories.CoachReadRepository
import dev.healthlog.android.repositories.DisclaimerAckRepository
import dev.healthlog.android.repositories.FamilyHistoryRepository
import dev.healthlog.android.repositories.InsightsTargetsRepository
import dev.healthlog.android.repositories.MeasurementCategoriesRepository
import dev.healthlog.android.repositories.MeasurementsRepository
import dev.healthlog.android.repositories.MedicationTherapyLogRepository
import dev.healthlog.android.repositories.MedicationsRepository
import dev.healthlog.android.repositories.MetricInsightsRepository
import dev.healthlog.android.repositories.MfaEnrollmentRepository
import dev.healthlog.android.repositories.ModuleGateRepository
import dev.healthlog.android.repositories.NightscoutRepository
import dev.healthlog.android.repositories.OAuthIntegrationRepository
import dev.healthlog.android.repositories.OnboardingTourRepository
import dev.healthlog.android.repositories.OutboxQueue
import dev.healthlog.android.repositories.OutboxReplayService
import dev.healthlog.android.repositories.OutboxReplaySessionGate
import dev.healthlog.android.repositories.OutboxStore
import dev.healthlog.android.repositories.PasskeyRepository
import dev.healthlog.android.repositories.SessionsRepository
import dev.healthlog.android.repositories.SettingsRepository
import dev.healthlog.android.repositories.SetupRepository
import dev.healthlog.android.repositories.SetupTransport
import dev.healthlog.android.repositories.SourcePriorityRepository
import dev.healthlog.android.repositories.SyncStateRepository
import dev.healthlog.android.repositories.WhoopRepository
import dev.healthlog.android.repositories.WithingsRepository
import dev.healthlog.android.repositories.attachDeadLetterSink
import dev.healthlog.android.repositories.attachDiscardSink
import dev.healthlog.android.repositories.runOnce
import dev.healthlog.android.repositories.setAlreadyTakenNotifier
import dev.healthlog.android.services.AIConsentStore
import dev.healthlog.android.services.APIClient
import dev.healthlog.android.services.AuthService
import dev.healthlog.android.services.AuthenticatedSessionLeaseRegistry
import dev.healthlog.android.services.CertificatePinner
import dev.healthlog.android.services.ConfiguredServerSnapshot
import dev.healthlog.android.services.DeviceProfile
import dev.healthlog.android.services.HLLog
import dev.healthlog.android.services.HealthSync
import dev.healthlog.android.services.KeychainKey
import dev.healthlog.android.services.KeychainStoring
import dev.healthlog.android.services.NetworkPathMonitor
import dev.healthlog.android.services.OidcAuthenticating
import dev.healthlog.android.services.Reachability
import dev.healthlog.android.services.RefreshCoordinator
import dev.healthlog.android.services.RefreshOutcome
import dev.healthlog.android.services.ServerHealthSignal
import dev.healthlog.android.services.StepUpElevationService
import dev.healthlog.android.services.WhoopConnecting
import dev.healthlog.android.services.isMfaEnrollmentHeld
import dev.healthlog.android.services.probeHealth
import dev.healthlog.android.services.setMfaEnrollmentHandler
import dev.healthlog.android.util.AppEnvironment
import dev.healthlog.android.util.Bundle
import dev.healthlog.android.util.ProfileTimeZoneBox
import dev.healthlog.android.util.UserDefaults
import dev.healthlog.android.widgetshared.ExternalTakeLog
import dev.healthlog.android.widgetshared.ResolvedDoseLedger
import java.io.File
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient

/** Builds every service and store of the app and joins them. `:platform` hands in what only Android can do. */
class AppContainer(
    environment: AppEnvironment,
    val keychain: KeychainStoring,
    val defaults: UserDefaults,
    networkPathMonitor: NetworkPathMonitor,
    openOutboxStore: suspend () -> OutboxStore,
    openCache: suspend () -> SWRCache,
    webAuthenticationDriver: OidcAuthenticating?,
    /** The folder of the files that are not a database. Null: nothing is kept over a restart. */
    filesDirectory: File? = null,
    val deviceProfile: DeviceProfile = DeviceProfile.phone,
    httpClient: OkHttpClient = OkHttpClient(),
    whoopConnector: WhoopConnecting? = null,
    /** Whether the lock of the app is on until someone decides. Off on a phone without a lock of its own, which nobody could open again. */
    lockByDefault: Boolean = true,
) {
    /** Read by pages, so it is Compose state. */
    var environment: AppEnvironment by mutableStateOf(environment)
        internal set

    // MARK: Core infrastructure

    internal val unauthorizedRef = UnauthorizedHandlerRef()
    val reachability = Reachability(networkPathMonitor)
    val api = APIClient(
        environment = environment,
        keychain = keychain,
        pinner = CertificatePinner(fromBundle = Bundle.main),
        httpClient = httpClient,
        isOnline = reachability.isOnlineStream,
        onUnauthorized = { unauthorizedRef.invoke() },
        refreshHandler = { attemptRefresh() },
    )
    val outbox = OutboxQueue(
        openStore = openOutboxStore,
        currentOwnerProvider = { keychain.getString(KeychainKey.userID) ?: keychain.getString(KeychainKey.lastSessionUserID) },
    )
    val swr = SWRCoordinator(openCache = openCache, reachability = reachability)
    val cacheInvalidator = CacheInvalidator(swr)
    val auth = AuthService(api = api, keychain = keychain)
    val refreshCoordinator = RefreshCoordinator(refresh = { auth.refresh() })
    private val serverHealth = ServerHealthSignal()
    internal val authenticatedSessionRegistry = AuthenticatedSessionLeaseRegistry()
    internal val ownerIDProvider: () -> String? = { keychain.getString(KeychainKey.userID) }
    val profileTimeZoneBox: ProfileTimeZoneBox = ProfileTimeZoneBox.shared
    internal val medicationSlotGate = MedicationSlotMaterializationGate(defaults)
    internal val capabilityFreshness = ServerCapabilityFreshness(defaults)
    internal val foregroundNetworkThrottle = ForegroundRefreshThrottle(window = 8.0)
    internal val swrCacheSweepThrottle = ForegroundRefreshThrottle(window = 60.0 * 60)
    val onboardingDraft = OnboardingDraftStore()

    /** The doses resolved on this device. The repository writes it, the store reads it. */
    internal val resolvedDoseLedger = ResolvedDoseLedger(url = filesDirectory?.resolve(ResolvedDoseLedger.filename))

    /** The doses taken while the app was not on the screen. A notification writes it, the store offers the undo. */
    val externalTakeLog = ExternalTakeLog(url = filesDirectory?.resolve(ExternalTakeLog.filename))

    // MARK: Repositories

    val measurementsRepo = MeasurementsRepository(api = api, swr = swr)
    val medicationsRepo = MedicationsRepository(
        api = api, outbox = outbox, swr = swr, ownDoseLedger = resolvedDoseLedger, capabilityDefaults = defaults,
    )
    val medicationTherapyLogRepo = MedicationTherapyLogRepository(api)
    val metricInsightsRepo = MetricInsightsRepository(
        api = api,
        consentGate = { statusFamilyConsent() },
        swr = swr,
        serverResolvesConsent = { statusFamilyConsent() },
    )
    val bloodPressureTimeOfDayRepo = BloodPressureTimeOfDayRepository(api)
    val chartContextRepo = ChartContextRepository(api)
    val coachReadRepo = CoachReadRepository(api)
    internal val insightsTargetsRepo = InsightsTargetsRepository(api = api, swr = swr)
    internal val settingsRepo = SettingsRepository(api)
    internal val moduleGateRepo = ModuleGateRepository(api)
    internal val syncStateRepo = SyncStateRepository(api)
    internal val disclaimerAckRepo = DisclaimerAckRepository(api)
    internal val onboardingTourRepo = OnboardingTourRepository(api)
    internal val mfaEnrollmentRepo = MfaEnrollmentRepository(api)
    val setupRepo: SetupTransport = SetupRepository(api)
    val measurementCategoriesRepo = MeasurementCategoriesRepository(api)
    internal val coachAboutMeRepo = CoachAboutMeRepository(api)
    internal val allergiesRepo = AllergiesRepository(api = api, outbox = outbox, swr = swr)
    internal val familyHistoryRepo = FamilyHistoryRepository(api = api, outbox = outbox, swr = swr)
    internal val accountSecurityRepo = AccountSecurityRepository(api)
    val accountDataResetRepo = AccountDataResetRepository(api)
    internal val sourcePriorityRepo = SourcePriorityRepository(api)
    val outboxReplay = OutboxReplayService(
        outbox = outbox,
        medicationsRepo = medicationsRepo,
        allergiesRepo = allergiesRepo,
        familyHistoryRepo = familyHistoryRepo,
        currentUserProvider = ownerIDProvider,
        serverHealthDegraded = { serverHealth.isKnownDegraded() },
        rerunSleep = { delay(it.seconds) },
        sessionGate = OutboxReplaySessionGate.live(
            keychain = keychain,
            isHeld = { api.isMfaEnrollmentHeld() },
            refresh = { attemptRefresh() },
        ),
    )

    // MARK: Stores

    val authStore = AuthStore(auth = auth, keychain = keychain, authenticatedSessionRegistry = authenticatedSessionRegistry, defaults = defaults)
    val backendAvailability = BackendAvailability(authStore = authStore, hasServerAddress = environment.isServerConfigured)
    val appRouter = AppRouter()
    val undoCoordinator = UndoCoordinator()
    val syncStateStore = SyncStateStore(syncStateRepo)
    val alreadyTakenNotice = AlreadyTakenNoticeStore()
    val aiCapabilityGate = AICapabilityGate()
    val moduleGate = ModuleGate(moduleGateRepo, aiCapabilityGate = aiCapabilityGate)
    val aiConsentStore = AIConsentStore(keychain = keychain, defaults = defaults)
    val aiProviderStore = AIProviderStore(AIProviderRepository(api), swr = swr)
    val medicationsStore = MedicationsStore(
        repo = medicationsRepo,
        swr = swr,
        undoCoordinator = undoCoordinator,
        resolvedDoseLedger = resolvedDoseLedger,
        capabilityDefaults = defaults,
        externalTakeLog = externalTakeLog,
    )
    val medicationVisibilityStore = MedicationVisibilityStore(defaults = defaults, ownerIDProvider = ownerIDProvider)
    val insightsTargetsStore = InsightsTargetsStore(insightsTargetsRepo)
    val insightsStore = InsightsStore(metricInsightsRepo)
    val settingsStore = SettingsStore(
        repo = settingsRepo,
        defaults = defaults,
        swr = swr,
        authenticatedSessionRegistry = authenticatedSessionRegistry,
        userIDProvider = ownerIDProvider,
        lockByDefault = lockByDefault,
    )
    val avatarStore = AvatarStore(AvatarRepository(api), refreshProfile = settingsStore::load)
    val accountSecurityStore = AccountSecurityStore(accountSecurityRepo, StepUpElevationService(accountSecurityRepo), adoptSession = auth::adoptRotatedSession)
    val sessionsStore = SessionsStore(SessionsRepository(api), serverVersion = accountSecurityRepo::serverVersion)
    val passkeyManagementStore = PasskeyManagementStore(PasskeyRepository(api))
    val sourcePriorityStore = SourcePriorityStore(sourcePriorityRepo)
    val withingsIntegrationStore = WithingsIntegrationStore(WithingsRepository(api))
    val whoopIntegrationStore = WhoopIntegrationStore(
        repo = WhoopRepository(api),
        connector = whoopConnector,
        baseURLProvider = { this.environment.baseURL },
        authenticatedSessionRegistry = authenticatedSessionRegistry,
        userIDProvider = ownerIDProvider,
    )
    val ouraIntegrationStore = OuraIntegrationStore(OAuthIntegrationRepository(api, OAuthIntegrationRepository.Provider.oura))
    val polarIntegrationStore = PolarIntegrationStore(OAuthIntegrationRepository(api, OAuthIntegrationRepository.Provider.polar))
    val fitbitIntegrationStore = FitbitIntegrationStore(OAuthIntegrationRepository(api, OAuthIntegrationRepository.Provider.fitbit))
    val stravaIntegrationStore = StravaIntegrationStore(OAuthIntegrationRepository(api, OAuthIntegrationRepository.Provider.strava))
    val nightscoutIntegrationStore = NightscoutIntegrationStore(NightscoutRepository(api))
    val disclaimerAckStore = DisclaimerAckStore(disclaimerAckRepo)
    val onboardingTourStore = OnboardingTourStore(onboardingTourRepo, defaults = defaults)
    val mfaEnrollmentGateStore = MfaEnrollmentGateStore(mfaEnrollmentRepo, hold = MfaEnrollmentHoldControl.live(api), defaults = defaults)

    val setupStore = SetupStore(setupRepo, isOpen = { SetupFeature.isOpen(defaults) })
    val coachAboutMeStore = CoachAboutMeStore(coachAboutMeRepo)
    val allergiesStore = AllergiesStore(allergiesRepo, undo = undoCoordinator)

    /** Set by `connectHealthSync`. Null in a test that has no phone: then there is no Health Connect. */
    var healthSync: HealthSync? = null
        internal set

    /** Set by `connectLocalReminders`. Null in a test that has no phone. */
    var localReminders: LocalReminderFeed? = null
        internal set

    /** For what runs as long as the app and draws nothing. */
    internal val background = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var replayLoopTask: Job? = null

    init {
        authStore.oidcAuthenticator = webAuthenticationDriver
        medicationsStore.bindAuthenticatedSessionRegistry(authenticatedSessionRegistry, ownerIDProvider = ownerIDProvider)
        medicationsStore.derivedIntakeSynthesisEnabledProvider = { medicationSlotGate.synthesisEnabled }
        medicationsStore.profileTimeZoneProvider = { profileTimeZoneBox.current }
        settingsStore.onProfileTimeZoneChange = profileTimeZoneBox::update
        // A module the server calls off goes in the same moment.
        background.launch { api.setModuleDisabledHandler { module -> moduleGate.applyDisabled(wireKey = module) } }
        // The first refusal of a session raises the page in the same moment.
        background.launch { api.setMfaEnrollmentHandler { withContext(Dispatchers.Main) { mfaEnrollmentGateStore.syncWithHold() } } }
        wireLogoutHooks()
    }

    /** From `HealthLogApp+LaunchSession.swift`: a stored session counts before any page is there, so a start shows no sign-in in between. */
    fun activateStoredSession() {
        if (authStore.restoreStoredSessionAtLaunch()) HLLog.auth.notice("launch: stored session admitted before any page")
    }

    /** From `ConfiguredServerSnapshot.swift`: the same address the requests go to. */
    val configuredServer: ConfiguredServerSnapshot
        get() = ConfiguredServerSnapshot(baseURL = environment.baseURL)

    /**
     * Begins the work that never ends: the network and the outbox. Swift
     * starts it in the initialiser; a test builds the container without.
     */
    fun start() {
        if (replayLoopTask != null) return
        backendAvailability.start(reachability)
        syncStateStore.bindOutbox(outbox)
        syncStateStore.bindRevalidations(swr)
        replayLoopTask = background.launch {
            // The sinks before anything can be sent: a write that is given up is never gone without a word.
            outboxReplay.attachDeadLetterSink { count -> withContext(Dispatchers.Main) { syncStateStore.noteDeadLettered(count) } }
            outboxReplay.attachDiscardSink { notices -> withContext(Dispatchers.Main) { syncStateStore.noteDiscarded(notices) } }
            outboxReplay.setAlreadyTakenNotifier { already -> withContext(Dispatchers.Main) { alreadyTakenNotice.show(already) } }
            reachability.setProbe {
                val outcome = api.probeHealth()
                serverHealth.record(outcome)
                outcome.reachable
            }
            outbox.prepareStore()
            reachability.isOnlineStream.collect { online ->
                if (online && reachability.confirmedReachable()) outboxReplay.runOnce()
            }
        }
    }

    /** One at a time, however many requests met the dead token. */
    private suspend fun attemptRefresh(): RefreshOutcome = refreshCoordinator.attemptRefresh()

    /**
     * `statusFamilyConsentGate`, from `AppContainer+ChartDetail.swift`: a server
     * that reports what the account may do with AI resolves the consent itself.
     * An older one leaves it to the app, which asks what was agreed to here.
     */
    private fun statusFamilyConsent(): Boolean =
        moduleGate.reportsAICapabilities || aiProviderStore.config?.let { hasRequiredServerAIConsent(it, aiConsentStore) } == true

    /** The page of one kind. Every way to it goes through here. */
    fun makeChartDetailStore(kind: MetricKind): ChartDetailStore = ChartDetailStore(
        kind = kind,
        measurementsRepo = measurementsRepo,
        insightsRepo = metricInsightsRepo,
        consentGate = ::statusFamilyConsent,
        heightCmProvider = { settingsStore.profile?.heightCm },
    )
}

// omitted: achievementsRepo, achievementsStore: each comes with its area
// inlined: aiProviderRepo, avatarRepo, sessionsRepo, passkeyRepo, withingsRepo, whoopRepo, ouraRepo, polarRepo, fitbitRepo, stravaRepo, nightscoutRepo: made for their stores, nobody else reads them
// omitted: analyticsRepo, backgroundSync, badgeRefreshCoalescer, celebrationCoordinator: each comes with its area
// omitted: chartsStore, clinicalLabRecordsStore, coachCadenceSuggestionsStore, coachNudgeStore: each comes with its area
// omitted: customMetricsRepo, customMetricsStore, cycleGate, cycleRepo, cycleStore, dailyBriefingStore: each comes with its area
// omitted: dailyStatsForegroundThrottle, dashboardLayoutStore, dashboardRepo, dashboardStore, deepLinks: each comes with its area
// omitted: deliveryPreferencesStore, diabetesStore, dismissedHintsStore: each comes with its area
// omitted: doctorReport, doctorReportStore, documentsRepo, documentsStore, ecgHealthSyncStore, ecgSync: each comes with its area
// omitted: emergencyWalletStore, environmentRepo, environmentStore, familyHistoryStore: each comes with its area
// omitted: foregroundCheapThrottle, glp1LocalRepo: each comes with its area
// inlined: healthKit, healthKitDailyStatsSync, healthKitHRBucketSync, healthKitUploader, hkReadinessStore: healthSync
// omitted: healthScoreStore, illnessRepo, illnessStore, imagingStore, injectionSitePrefsRepo: each comes with its area
// omitted: injectionSitePrefsStore, insightsLayoutRepo, insightsLayoutStore, insightsPrefetch: each comes with its area
// omitted: labsRepo, labsStore, legacyStandaloneDefaults, legacyStandaloneStoreBase, liveHealthKitTodayStore: each comes with its area
// omitted: localDoctorReportStore, measurementReminderRepo, measurementRemindersStore: each comes with its area
// omitted: measurementsStore, medicationHealthSyncStore, medicationLiveActivityController: each comes with its area
// omitted: medicationReminderDelivery, mentalHealthRepo, mentalHealthStore: each comes with its area
// omitted: moodHealthSyncStore, moodRepo, moodStore: each comes with its area
// omitted: moodTagCatalogRepo, moodTagCatalogStore, moodTagManagementStore: each comes with its area
// omitted: notificationClearOnLogoutHook, notifications, nutrientDailySync, nutrientReadRepo: each comes with its area
// omitted: nutrientStore, onDeviceBriefingService: each comes with its area
// omitted: ownerPartitionCleanup: each comes with its area
// omitted: pushRelay, reminderPlanning, seizuresStore, serverStatsRepos, serverStatsStores: each comes with its area
// omitted: sessionEndedNoticeHook, sleepInsightsRepo, sleepNightRepo: each comes with its area
// omitted: smartReminderPhraseService, spotlightCoordinator: each comes with its area
// omitted: trendObservationsService, watchSession, wellnessCardVisibilityStore: each comes with its area
// omitted: widgetSnapshotWriter: each comes with its area
