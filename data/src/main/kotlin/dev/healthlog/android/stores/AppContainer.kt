package dev.healthlog.android.stores

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.healthlog.android.cache.CacheInvalidator
import dev.healthlog.android.cache.SWRCache
import dev.healthlog.android.cache.SWRCoordinator
import dev.healthlog.android.models.MetricKind
import dev.healthlog.android.repositories.BloodPressureTimeOfDayRepository
import dev.healthlog.android.repositories.ChartContextRepository
import dev.healthlog.android.repositories.CoachReadRepository
import dev.healthlog.android.repositories.DisclaimerAckRepository
import dev.healthlog.android.repositories.InsightsTargetsRepository
import dev.healthlog.android.repositories.MeasurementsRepository
import dev.healthlog.android.repositories.MedicationTherapyLogRepository
import dev.healthlog.android.repositories.MedicationsRepository
import dev.healthlog.android.repositories.MetricInsightsRepository
import dev.healthlog.android.repositories.MfaEnrollmentRepository
import dev.healthlog.android.repositories.ModuleGateRepository
import dev.healthlog.android.repositories.OnboardingTourRepository
import dev.healthlog.android.repositories.OutboxKind
import dev.healthlog.android.repositories.OutboxPayloadCiphering
import dev.healthlog.android.repositories.OutboxQueue
import dev.healthlog.android.repositories.OutboxReplayService
import dev.healthlog.android.repositories.OutboxReplaySessionGate
import dev.healthlog.android.repositories.OutboxStore
import dev.healthlog.android.repositories.SettingsRepository
import dev.healthlog.android.repositories.SyncStateRepository
import dev.healthlog.android.repositories.attachDeadLetterSink
import dev.healthlog.android.repositories.attachDiscardSink
import dev.healthlog.android.repositories.reconcileOwnDoseNotes
import dev.healthlog.android.repositories.runOnce
import dev.healthlog.android.repositories.setAlreadyTakenNotifier
import dev.healthlog.android.services.APIClient
import dev.healthlog.android.services.AuthService
import dev.healthlog.android.services.AuthenticatedSessionLeaseRegistry
import dev.healthlog.android.services.CertificatePinner
import dev.healthlog.android.services.ConfiguredServerSnapshot
import dev.healthlog.android.services.DeviceProfile
import dev.healthlog.android.services.HLLog
import dev.healthlog.android.services.KeychainKey
import dev.healthlog.android.services.KeychainStoring
import dev.healthlog.android.services.NetworkPathMonitor
import dev.healthlog.android.services.OidcAuthenticating
import dev.healthlog.android.services.Reachability
import dev.healthlog.android.services.RefreshCoordinator
import dev.healthlog.android.services.RefreshOutcome
import dev.healthlog.android.services.ServerHealthSignal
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
    /** Seals the files in it that hold health data. Null: none is written. */
    fileCipher: OutboxPayloadCiphering? = null,
    val deviceProfile: DeviceProfile = DeviceProfile.phone,
    httpClient: OkHttpClient = OkHttpClient(),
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

    val measurementsRepo = MeasurementsRepository(api = api, swr = swr, outbox = outbox, profileTimeZone = { profileTimeZoneBox.current })
    val medicationsRepo = MedicationsRepository(
        api = api, outbox = outbox, swr = swr, ownDoseLedger = resolvedDoseLedger, capabilityDefaults = defaults,
    )
    val medicationTherapyLogRepo = MedicationTherapyLogRepository(api, outbox)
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
    val undoCoordinator = UndoCoordinator()
    val moduleGate = ModuleGate(moduleGateRepo)

    /** Labs, documents, visits, readings, nutrition, workouts and the journals of a GLP-1 medication. */
    val bodyData = BodyDataContainer(
        api = api,
        outbox = outbox,
        swr = swr,
        defaults = defaults,
        medicationsRepo = medicationsRepo,
        measurementsRepo = measurementsRepo,
        moduleGate = moduleGate,
        undoCoordinator = undoCoordinator,
        filesDirectory = filesDirectory,
        fileCipher = fileCipher,
        ownerIDProvider = ownerIDProvider,
        selectedRecord = { api.selectedAccountID() },
    )
    val outboxReplay = OutboxReplayService(
        outbox = outbox,
        medicationsRepo = medicationsRepo,
        currentUserProvider = ownerIDProvider,
        serverHealthDegraded = { serverHealth.isKnownDegraded() },
        rerunSleep = { delay(it.seconds) },
        sessionGate = OutboxReplaySessionGate.live(
            keychain = keychain,
            isHeld = { api.isMfaEnrollmentHeld() },
            refresh = { attemptRefresh() },
        ),
        measurementsRepo = measurementsRepo,
        userThresholdsRepo = bodyData.userThresholdsRepo,
        therapyLogRepo = medicationTherapyLogRepo,
        labsRepo = bodyData.labsRepo,
        customMetricsRepo = bodyData.customMetricsRepo,
        nutrientReadRepo = bodyData.nutrientReadRepo,
    )

    // MARK: Stores

    val authStore = AuthStore(auth = auth, keychain = keychain, authenticatedSessionRegistry = authenticatedSessionRegistry)
    val backendAvailability = BackendAvailability(authStore = authStore, hasServerAddress = environment.isServerConfigured)
    val appRouter = AppRouter()
    val syncStateStore = SyncStateStore(syncStateRepo)
    val alreadyTakenNotice = AlreadyTakenNoticeStore(defaults)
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
    )
    val disclaimerAckStore = DisclaimerAckStore(disclaimerAckRepo)
    val onboardingTourStore = OnboardingTourStore(onboardingTourRepo, defaults = defaults)
    val mfaEnrollmentGateStore = MfaEnrollmentGateStore(mfaEnrollmentRepo, hold = MfaEnrollmentHoldControl.live(api), defaults = defaults)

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
        medicationsRepo.profileTimeZoneProvider = { profileTimeZoneBox.current }
        bodyData.bind(authenticatedSessionRegistry, ownerIDProvider = ownerIDProvider)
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
            outboxReplay.attachDeadLetterSink { count ->
                withContext(Dispatchers.Main) {
                    syncStateStore.noteDeadLettered(count)
                    medicationsStore.readAfterQueueRefusal()
                }
            }
            // What was given up still shows as done. The doses are read again, or a dose nobody recorded would pass for taken.
            outboxReplay.attachDiscardSink { notices ->
                withContext(Dispatchers.Main) {
                    syncStateStore.noteDiscarded(notices)
                    if (notices.any { it.kind in doseKinds }) medicationsStore.readAfterQueueRefusal()
                }
            }
            // As on iOS a quiet notification, which waits until it is read. The shell says it where the phone shows none.
            outboxReplay.setAlreadyTakenNotifier { already ->
                val isSaid = localReminders?.sayAlreadyTaken(already) == true
                withContext(Dispatchers.Main) {
                    if (!isSaid) alreadyTakenNotice.show(already)
                    medicationsStore.readAfterQueueRefusal()
                }
            }
            bodyData.documentUploads.onGivenUp = { noteGivenUpUploads(isInFront = false) }
            reachability.setProbe {
                val outcome = api.probeHealth()
                serverHealth.record(outcome)
                outcome.reachable
            }
            outbox.prepareStore()
            // Before anything is sent and before a dose that waits can show as open.
            medicationsRepo.reconcileOwnDoseNotes(owner = ownerIDProvider())
            withContext(Dispatchers.Main) { medicationsStore.foldResolvedDoseLedger() }
            reachability.isOnlineStream.collect { online ->
                if (online && reachability.confirmedReachable()) {
                    outboxReplay.runOnce()
                    background.launch { bodyData.documentUploads.resume() }
                }
            }
        }
    }

    /** The writes a page of the medications shows as done before they are. */
    private val doseKinds = setOf(
        OutboxKind.takeMedication, OutboxKind.logMedicationIntake, OutboxKind.updateIntake, OutboxKind.deleteIntake,
    ).map { it.rawValue }

    /** One at a time, however many requests met the dead token. */
    private suspend fun attemptRefresh(): RefreshOutcome = refreshCoordinator.attemptRefresh()

    /**
     * `statusFamilyConsentGate`, from `AppContainer+ChartDetail.swift`: a server
     * that reports what the account may do with AI resolves the consent itself.
     * An older one leaves it to the app, and the app has no page yet where
     * someone could agree. So it asks for nothing there.
     */
    private fun statusFamilyConsent(): Boolean = moduleGate.reportsAICapabilities

    /** The page of one kind. Every way to it goes through here. */
    fun makeChartDetailStore(kind: MetricKind): ChartDetailStore = ChartDetailStore(
        kind = kind,
        measurementsRepo = measurementsRepo,
        insightsRepo = metricInsightsRepo,
        consentGate = ::statusFamilyConsent,
        heightCmProvider = { settingsStore.profile?.heightCm },
    )
}

// omitted: accountDataResetRepo, accountSecurityRepo, accountSecurityStore, achievementsRepo, achievementsStore: each comes with its area
// omitted: aiCapabilityGate, aiConsentStore, aiProviderRepo, aiProviderStore, allergiesRepo, allergiesStore, analyticsRepo: each comes with its area
// omitted: avatarRepo, avatarStore, backgroundSync, badgeRefreshCoalescer, celebrationCoordinator, chartsStore: each comes with its area
// omitted: clinicalLabRecordsStore, coachAboutMeRepo, coachCadenceSuggestionsStore, coachNudgeStore, cycleGate, cycleRepo: each comes with its area
// omitted: cycleStore, dailyBriefingStore, dailyStatsForegroundThrottle, dashboardLayoutStore, dashboardRepo: each comes with its area
// omitted: dashboardStore, deepLinks, deliveryPreferencesStore, diabetesStore, dismissedHintsStore, doctorReport: each comes with its area
// omitted: doctorReportStore, ecgHealthSyncStore, ecgSync, emergencyWalletStore, environmentRepo, environmentStore: each comes with its area
// omitted: familyHistoryRepo, familyHistoryStore, fitbitIntegrationStore, fitbitRepo, foregroundCheapThrottle, healthKit: each comes with its area
// omitted: healthKitDailyStatsSync, healthKitHRBucketSync, healthKitUploader, healthScoreStore, hkReadinessStore: each comes with its area
// omitted: illnessRepo, illnessStore, insightsLayoutRepo, insightsLayoutStore, insightsPrefetch, legacyStandaloneDefaults: each comes with its area
// omitted: legacyStandaloneStoreBase, liveHealthKitTodayStore, localDoctorReportStore, measurementCategoriesRepo: each comes with its area
// omitted: medicationHealthSyncStore, medicationLiveActivityController, medicationReminderDelivery, mentalHealthRepo: each comes with its area
// omitted: mentalHealthStore, moodHealthSyncStore, moodRepo, moodStore, moodTagCatalogRepo, moodTagCatalogStore: each comes with its area
// omitted: moodTagManagementStore, nightscoutIntegrationStore, nightscoutRepo, notificationClearOnLogoutHook, notifications: each comes with its area
// omitted: nutrientDailySync, onDeviceBriefingService, ouraIntegrationStore, ouraRepo, ownerPartitionCleanup: each comes with its area
// omitted: passkeyManagementStore, passkeyRepo, polarIntegrationStore, polarRepo, pushRelay, reminderPlanning: each comes with its area
// omitted: seizuresStore, serverStatsRepos, serverStatsStores, sessionEndedNoticeHook, sessionsRepo, sessionsStore: each comes with its area
// omitted: setupStore, sleepInsightsRepo, sleepNightRepo, smartReminderPhraseService, spotlightCoordinator: each comes with its area
// omitted: stravaIntegrationStore, stravaRepo, trendObservationsService, watchSession, wellnessCardVisibilityStore: each comes with its area
// omitted: whoopIntegrationStore, whoopRepo, widgetSnapshotWriter, withingsIntegrationStore, withingsRepo: each comes with its area
// omitted: customMetricsRepo, customMetricsStore, documentsRepo, documentsStore, glp1LocalRepo, imagingStore: stand in `bodyData`, with extensions of these names
// omitted: injectionSitePrefsRepo, injectionSitePrefsStore, labsRepo, labsStore, measurementReminderRepo: stand in `bodyData`, with extensions of these names
// omitted: measurementRemindersStore, measurementsStore, nutrientReadRepo, nutrientStore: stand in `bodyData`, with extensions of these names
