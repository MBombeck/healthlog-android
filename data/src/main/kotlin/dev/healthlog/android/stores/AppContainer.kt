package dev.healthlog.android.stores

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.healthlog.android.cache.CacheInvalidator
import dev.healthlog.android.cache.SWRCache
import dev.healthlog.android.cache.SWRCoordinator
import dev.healthlog.android.models.AICapabilityKey
import dev.healthlog.android.models.MetricKind
import dev.healthlog.android.models.SetupFeature
import dev.healthlog.android.repositories.AIProviderRepository
import dev.healthlog.android.repositories.AccountDataResetRepository
import dev.healthlog.android.repositories.AccountSecurityRepository
import dev.healthlog.android.repositories.AllergiesRepository
import dev.healthlog.android.repositories.AvatarRepository
import dev.healthlog.android.repositories.BloodPressureTimeOfDayRepository
import dev.healthlog.android.repositories.ChartContextRepository
import dev.healthlog.android.repositories.CoachReadRepository
import dev.healthlog.android.repositories.CycleRepository
import dev.healthlog.android.repositories.DiabetesRepository
import dev.healthlog.android.repositories.DisclaimerAckRepository
import dev.healthlog.android.repositories.EmergencyProfileRepository
import dev.healthlog.android.repositories.EnvironmentRepository
import dev.healthlog.android.repositories.FamilyHistoryRepository
import dev.healthlog.android.repositories.IllnessRepository
import dev.healthlog.android.repositories.InsightsTargetsRepository
import dev.healthlog.android.repositories.MeasurementCategoriesRepository
import dev.healthlog.android.repositories.MeasurementsRepository
import dev.healthlog.android.repositories.MedicationIngredientsRepository
import dev.healthlog.android.repositories.MedicationPhaseConfigRepository
import dev.healthlog.android.repositories.MedicationTherapyLogRepository
import dev.healthlog.android.repositories.MedicationsRepository
import dev.healthlog.android.repositories.MentalHealthRepository
import dev.healthlog.android.repositories.MetricInsightsRepository
import dev.healthlog.android.repositories.MfaEnrollmentRepository
import dev.healthlog.android.repositories.ModuleGateRepository
import dev.healthlog.android.repositories.MoodRelationsRepository
import dev.healthlog.android.repositories.MoodRepository
import dev.healthlog.android.repositories.MoodTagCatalogRepository
import dev.healthlog.android.repositories.NightscoutRepository
import dev.healthlog.android.repositories.OAuthIntegrationRepository
import dev.healthlog.android.repositories.OnboardingTourRepository
import dev.healthlog.android.repositories.OutboxKind
import dev.healthlog.android.repositories.OutboxPayloadCiphering
import dev.healthlog.android.repositories.OutboxQueue
import dev.healthlog.android.repositories.OutboxReplayService
import dev.healthlog.android.repositories.OutboxReplaySessionGate
import dev.healthlog.android.repositories.OutboxStore
import dev.healthlog.android.repositories.PasskeyRepository
import dev.healthlog.android.repositories.PractitionersRepository
import dev.healthlog.android.repositories.QuestionnaireWordingRepository
import dev.healthlog.android.repositories.SeizuresRepository
import dev.healthlog.android.repositories.SessionsRepository
import dev.healthlog.android.repositories.SettingsRepository
import dev.healthlog.android.repositories.SetupRepository
import dev.healthlog.android.repositories.SetupTransport
import dev.healthlog.android.repositories.SourcePriorityRepository
import dev.healthlog.android.repositories.SyncStateRepository
import dev.healthlog.android.repositories.VaccinationsRepository
import dev.healthlog.android.repositories.WhoopRepository
import dev.healthlog.android.repositories.WithingsRepository
import dev.healthlog.android.repositories.attachDeadLetterSink
import dev.healthlog.android.repositories.attachDiscardSink
import dev.healthlog.android.repositories.reconcileOwnDoseNotes
import dev.healthlog.android.repositories.runOnce
import dev.healthlog.android.repositories.setAlreadyTakenNotifier
import dev.healthlog.android.services.AIConsentStore
import dev.healthlog.android.services.APIClient
import dev.healthlog.android.services.AuthService
import dev.healthlog.android.services.AuthenticatedSessionLeaseRegistry
import dev.healthlog.android.services.CertificatePinner
import dev.healthlog.android.services.ConfiguredServerSnapshot
import dev.healthlog.android.services.CycleGate
import dev.healthlog.android.services.DeviceProfile
import dev.healthlog.android.services.HLLog
import dev.healthlog.android.services.HealthSync
import dev.healthlog.android.services.InsightsPrefetchService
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
import dev.healthlog.android.services.ai.CoachChatStore
import dev.healthlog.android.services.isMfaEnrollmentHeld
import dev.healthlog.android.services.probeHealth
import dev.healthlog.android.services.setMfaEnrollmentHandler
import dev.healthlog.android.util.AppEnvironment
import dev.healthlog.android.util.Bundle
import dev.healthlog.android.util.NetworkReturn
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
import kotlinx.coroutines.flow.collectLatest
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
    whoopConnector: WhoopConnecting? = null,
    /** Whether the lock of the app is on until someone decides. Off on a phone without a lock of its own, which nobody could open again. */
    lockByDefault: Boolean = true,
    /** See [UndoCoordinator]. */
    readingTime: (seconds: Double) -> Double = { it },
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
        defaults = { defaults },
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
        consentGate = { briefingConsent() },
        swr = swr,
        serverResolvesConsent = { serverResolvesAIConsent() },
        statusTextAvailable = { showsStatusText() },
        onPage = { aiConsentStore.noteAIPage() },
    )
    val bloodPressureTimeOfDayRepo = BloodPressureTimeOfDayRepository(api)
    val chartContextRepo = ChartContextRepository(api)
    val coachReadRepo = CoachReadRepository(api)
    internal val moodRepo = MoodRepository(api = api, outbox = outbox, swr = swr, profileTimeZone = { profileTimeZoneBox.current })
    internal val moodRelationsRepo = MoodRelationsRepository(api = api, swr = swr)
    internal val moodTagCatalogRepo = MoodTagCatalogRepository(api)
    internal val mentalHealthRepo = MentalHealthRepository(api = api, outbox = outbox, swr = swr)
    internal val questionnaireWordingRepo = QuestionnaireWordingRepository(api = api, swr = swr, serverDefaults = defaults)
    internal val cycleRepo = CycleRepository(api = api, outbox = outbox, swr = swr)
    internal val insightsTargetsRepo = InsightsTargetsRepository(api = api, swr = swr)
    internal val settingsRepo = SettingsRepository(api)
    internal val moduleGateRepo = ModuleGateRepository(api)
    internal val syncStateRepo = SyncStateRepository(api)
    internal val disclaimerAckRepo = DisclaimerAckRepository(api)
    internal val onboardingTourRepo = OnboardingTourRepository(api)
    internal val mfaEnrollmentRepo = MfaEnrollmentRepository(api)
    val undoCoordinator = UndoCoordinator(readingTime)
    val aiCapabilityGate = AICapabilityGate()
    val moduleGate = ModuleGate(moduleGateRepo, aiCapabilityGate = aiCapabilityGate)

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
    internal val allergiesRepo = AllergiesRepository(api = api, outbox = outbox, swr = swr)
    internal val familyHistoryRepo = FamilyHistoryRepository(api = api, outbox = outbox, swr = swr)
    val illnessRepo = IllnessRepository(api = api, outbox = outbox)
    internal val vaccinationsRepo = VaccinationsRepository(api = api, swr = swr)
    internal val seizuresRepo = SeizuresRepository(api)
    internal val environmentRepo = EnvironmentRepository(api)
    internal val diabetesRepo = DiabetesRepository(api)
    val emergencyProfileRepo = EmergencyProfileRepository(api)
    val medicationPhaseConfigRepo = MedicationPhaseConfigRepository(api)
    val medicationIngredientsRepo = MedicationIngredientsRepository(api, bodyData.aiRunsRepo)
    val setupRepo: SetupTransport = SetupRepository(api)
    val measurementCategoriesRepo = MeasurementCategoriesRepository(api)
    internal val accountSecurityRepo = AccountSecurityRepository(api)
    val accountDataResetRepo = AccountDataResetRepository(api)
    internal val sourcePriorityRepo = SourcePriorityRepository(api)
    val outboxReplay = OutboxReplayService(
        outbox = outbox,
        medicationsRepo = medicationsRepo,
        currentUserProvider = ownerIDProvider,
        allergiesRepo = allergiesRepo,
        familyHistoryRepo = familyHistoryRepo,
        illnessRepo = illnessRepo,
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
        moodRepo = moodRepo,
        mentalHealthRepo = mentalHealthRepo,
        cycleRepo = cycleRepo,
    )

    // MARK: Stores

    val authStore = AuthStore(auth = auth, keychain = keychain, authenticatedSessionRegistry = authenticatedSessionRegistry, defaults = defaults)
    val backendAvailability = BackendAvailability(authStore = authStore, hasServerAddress = !environment.lacksServerAddress)
    val appRouter = AppRouter()
    val syncStateStore = SyncStateStore(syncStateRepo)
    val alreadyTakenNotice = AlreadyTakenNoticeStore(defaults)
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
    val allergiesStore = AllergiesStore(allergiesRepo, undo = undoCoordinator)
    val familyHistoryStore = FamilyHistoryStore(familyHistoryRepo, undo = undoCoordinator)
    val illnessStore = IllnessStore(illnessRepo, undo = undoCoordinator)
    val vaccinationsStore = VaccinationsStore(vaccinationsRepo, undo = undoCoordinator)

    /** Read when its page opens, never at the start. */
    val visitsStore = VisitsStore(bodyData.visitsRepo, undo = undoCoordinator)
    val practitionersStore = PractitionersStore(PractitionersRepository(api, swr), defaults = defaults)
    val seizuresStore = SeizuresStore(seizuresRepo, directory = filesDirectory)
    val environmentStore = EnvironmentStore(environmentRepo)
    val diabetesStore = DiabetesStore(diabetesRepo)
    val moodStore = MoodStore(moodRepo, undoCoordinator)
    val moodRelationsStore = MoodRelationsStore(moodRelationsRepo)
    val moodTagCatalogStore = MoodTagCatalogStore(moodTagCatalogRepo)
    val moodTagManagementStore = MoodTagManagementStore(moodTagCatalogRepo)
    val mentalHealthStore = MentalHealthStore(mentalHealthRepo, questionnaireWordingRepo, serverDefaults = defaults)
    val cycleGate = CycleGate(settingsStore, moduleGate)
    val cycleStore = CycleStore(cycleRepo, cycleGate, backendAvailability)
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

    /** Set by `connectHealthSync`. Null in a test that has no phone: then there is no Health Connect. */
    var healthSync: HealthSync? = null
        internal set

    /** Set by `connectLocalReminders`. Null in a test that has no phone. */
    var localReminders: LocalReminderFeed? = null
        internal set

    /** The start page, Insights, the coach, the reports and the records. */
    val overview = OverviewArea(
        api = api,
        swr = swr,
        outbox = outbox,
        defaults = defaults,
        measurementsRepo = measurementsRepo,
        ownerIDProvider = ownerIDProvider,
        authenticatedSessionRegistry = authenticatedSessionRegistry,
        moduleGate = moduleGate,
        aiCapabilityGate = aiCapabilityGate,
        briefingConsent = ::briefingConsent,
        reloadReminders = { bodyData.measurementRemindersStore.load(force = true) },
        coachChatStore = CoachChatStore(file = filesDirectory?.resolve("coach.sealed"), cipher = fileCipher),
    )

    val coachAboutMeStore = CoachAboutMeStore(overview.coachAboutMeRepo)

    /** Reads what the server writes once a day, before anybody opens Insights. */
    val insightsPrefetch = InsightsPrefetchService(
        metricInsightsRepo = metricInsightsRepo,
        shouldWarm = { withContext(Dispatchers.Main) { backendAvailability.isReachable } },
    )

    /** For what runs as long as the app and draws nothing. */
    internal val background = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var replayLoopTask: Job? = null

    init {
        appRouter.isModuleEnabled = moduleGate::isEnabled
        overview.dailyBriefingStore.onSurfaceAppeared = { aiConsentStore.noteAIPage() }
        authStore.oidcAuthenticator = webAuthenticationDriver
        medicationsStore.bindAuthenticatedSessionRegistry(authenticatedSessionRegistry, ownerIDProvider = ownerIDProvider)
        medicationsStore.derivedIntakeSynthesisEnabledProvider = { medicationSlotGate.synthesisEnabled }
        medicationsStore.profileTimeZoneProvider = { profileTimeZoneBox.current }
        medicationsRepo.profileTimeZoneProvider = { profileTimeZoneBox.current }
        bodyData.bind(authenticatedSessionRegistry, ownerIDProvider = ownerIDProvider)
        settingsStore.onProfileTimeZoneChange = profileTimeZoneBox::update
        outboxReplay.insightsLayoutRepo = overview.insightsLayoutRepo
        outboxReplay.coachAboutMeRepo = overview.coachAboutMeRepo
        // A refusal of the server closes what it names in the same moment.
        background.launch { api.setAIRefusalHandler { refusal -> withContext(Dispatchers.Main) { aiCapabilityGate.applyRefusal(refusal) } } }
        // Every change of the areas reaches the requests in the same moment: one that is on again is asked for at once.
        // omitted: launchModuleMap: the areas of the last session, for a start before the account has answered; the copy comes with the widgets
        api.moduleRoutes.update(modules = moduleGate.modules)
        moduleGate.observeModules { _, new -> api.moduleRoutes.update(modules = new) }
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
            cycleStore.followBoundaryReplays()
            reachability.setProbe {
                val outcome = api.probeHealth()
                serverHealth.record(outcome)
                outcome.reachable
            }
            outbox.prepareStore()
            // Before anything is sent and before a dose that waits can show as open.
            medicationsRepo.reconcileOwnDoseNotes(owner = ownerIDProvider())
            withContext(Dispatchers.Main) { medicationsStore.foldResolvedDoseLedger() }
            // iOS 1.8.0 asks once. A VPN that comes up after the network then leaves everything waiting until the app is opened anew.
            reachability.isOnlineStream.collectLatest { online ->
                if (!online) return@collectLatest
                if (!reachability.confirmedReachable()) {
                    if (!reachability.awaitServer()) return@collectLatest
                    withContext(Dispatchers.Main) { NetworkReturn.shared.noteServerReturn() }
                }
                // On its own: a network that goes again ends the asking, never a pass that is sending.
                background.launch {
                    outboxReplay.runOnce()
                    bodyData.documentUploads.resume()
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

    private fun serverResolvesAIConsent(): Boolean = aiCapabilityGate.reader.reportsCapabilities

    /** While the account may not have it the server sends none, and what this phone kept of it is not shown either. */
    private fun showsStatusText(): Boolean = aiCapabilityGate.reader.isAvailable(AICapabilityKey.statusText)

    /**
     * The sync gate of `makeInsightsConsentGates`, from `AppContainer+AIConsentGate.swift`:
     * the provider of the account is known, and the person agreed to it on
     * this phone. A server that reports what the account may do with AI does
     * not answer that, and opens nothing here.
     */
    private fun briefingConsent(): Boolean = aiProviderStore.config?.let { hasRequiredServerAIConsent(it, aiConsentStore) } == true

    /** The page of one kind. Every way to it goes through here. */
    fun makeChartDetailStore(kind: MetricKind): ChartDetailStore = ChartDetailStore(
        kind = kind,
        measurementsRepo = measurementsRepo,
        insightsRepo = metricInsightsRepo,
        heightCmProvider = { settingsStore.profile?.heightCm },
        // The latest one is the server's. Only the page of the body mass index asks.
        serverBMIProvider = if (kind == MetricKind.bmi) {
            { ChartDetailStore.serverBMILatest(targets = insightsTargetsStore.response) }
        } else {
            null
        },
    )
}

// omitted: achievementsRepo, backgroundSync, badgeRefreshCoalescer, chartsStore, clinicalLabRecordsStore: each comes with its area
// omitted: dailyStatsForegroundThrottle, deepLinks, deliveryPreferencesStore, ecgHealthSyncStore, ecgSync: each comes with its area
// omitted: emergencyWalletStore, foregroundCheapThrottle, legacyStandaloneDefaults, legacyStandaloneStoreBase: each comes with its area
// omitted: liveHealthKitTodayStore, localDoctorReportStore, medicationHealthSyncStore, medicationLiveActivityController: each comes with its area
// omitted: medicationReminderDelivery, moodHealthSyncStore, notificationClearOnLogoutHook, notifications, nutrientDailySync: each comes with its area
// omitted: onDeviceBriefingService, ownerPartitionCleanup, pushRelay, reminderPlanning, sessionEndedNoticeHook: each comes with its area
// omitted: smartReminderPhraseService, spotlightCoordinator, trendObservationsService, watchSession: each comes with its area
// omitted: nutritionMealImporter, makeHealthKitDeliverySink: each comes with its area
// omitted: wellnessCardVisibilityStore, widgetSnapshotWriter: each comes with its area
// inlined: healthKit, healthKitDailyStatsSync, healthKitHRBucketSync, healthKitUploader, hkReadinessStore: healthSync
// inlined: aiProviderRepo, avatarRepo, fitbitRepo, nightscoutRepo, ouraRepo, passkeyRepo, polarRepo, sessionsRepo: made for their stores, nobody else reads them
// inlined: stravaRepo, whoopRepo, withingsRepo: made for their stores, nobody else reads them
// inlined: achievementsStore, analyticsRepo, celebrationCoordinator, coachCadenceSuggestionsStore, coachNudgeStore: overview
// inlined: dailyBriefingStore, dashboardLayoutStore, dashboardRepo, dashboardStore, dismissedHintsStore, doctorReport: overview
// inlined: doctorReportStore, healthScoreStore, insightsLayoutRepo, insightsLayoutStore, serverStatsRepos: overview
// inlined: serverStatsStores, sleepInsightsRepo, sleepNightRepo: overview
// omitted: customMetricsRepo, customMetricsStore, documentsRepo, documentsStore, glp1LocalRepo, imagingStore: stand in `bodyData`, with extensions of these names
// omitted: injectionSitePrefsRepo, injectionSitePrefsStore, labsRepo, labsStore, measurementReminderRepo: stand in `bodyData`, with extensions of these names
// omitted: measurementRemindersStore, measurementsStore, nutrientReadRepo, nutrientStore: stand in `bodyData`, with extensions of these names
