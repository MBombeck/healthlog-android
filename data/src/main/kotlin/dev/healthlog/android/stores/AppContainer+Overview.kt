package dev.healthlog.android.stores

import dev.healthlog.android.cache.SWRCoordinator
import dev.healthlog.android.models.AICapabilityKey
import dev.healthlog.android.models.CoachChatMessage
import dev.healthlog.android.models.IntradayVitalDTO
import dev.healthlog.android.models.imaging.ReportLeafModule
import dev.healthlog.android.repositories.AICoachSettingsRepository
import dev.healthlog.android.repositories.AchievementsRepository
import dev.healthlog.android.repositories.AnalyticsRepository
import dev.healthlog.android.repositories.BloodPressureWeekRepository
import dev.healthlog.android.repositories.ClinicalSignalsRepository
import dev.healthlog.android.repositories.CoachAboutMeRepository
import dev.healthlog.android.repositories.CoachCadenceSuggestionsRepository
import dev.healthlog.android.repositories.CoachConversationHistoryRepository
import dev.healthlog.android.repositories.CoachFactsRepository
import dev.healthlog.android.repositories.ConsentReceiptRepository
import dev.healthlog.android.repositories.CorrelationsDiscoveryRepository
import dev.healthlog.android.repositories.DailyDigestRepository
import dev.healthlog.android.repositories.DashboardRepository
import dev.healthlog.android.repositories.DerivedMetricsRepository
import dev.healthlog.android.repositories.DismissedHintsRepository
import dev.healthlog.android.repositories.EcgRepository
import dev.healthlog.android.repositories.InsightsLayoutRepository
import dev.healthlog.android.repositories.InsightsRepository
import dev.healthlog.android.repositories.IntradayPulseRepository
import dev.healthlog.android.repositories.IntradayVitalRepository
import dev.healthlog.android.repositories.LifeEventsRepository
import dev.healthlog.android.repositories.MeasurementsRepository
import dev.healthlog.android.repositories.NarrativeRepository
import dev.healthlog.android.repositories.OutboxQueue
import dev.healthlog.android.repositories.PatternsRepository
import dev.healthlog.android.repositories.PersonalRecordsRepository
import dev.healthlog.android.repositories.RecoveryInsightsRepository
import dev.healthlog.android.repositories.ReportSelectionRepository
import dev.healthlog.android.repositories.RhythmEventsRepository
import dev.healthlog.android.repositories.ServerCapabilitiesRepository
import dev.healthlog.android.repositories.ShareLinkRepository
import dev.healthlog.android.repositories.SleepInsightsRepository
import dev.healthlog.android.repositories.SleepNightRepository
import dev.healthlog.android.repositories.TimelineRepository
import dev.healthlog.android.services.APIClient
import dev.healthlog.android.services.APIClientProtocol
import dev.healthlog.android.services.APIRequest
import dev.healthlog.android.services.AuthenticatedSessionLeaseRegistry
import dev.healthlog.android.services.DoctorReportService
import dev.healthlog.android.services.DoctorReportTmpSweeper
import dev.healthlog.android.services.HealthRecordExporter
import dev.healthlog.android.services.ReportFiles
import dev.healthlog.android.services.ai.CoachChatStore
import dev.healthlog.android.services.ai.CoachConversationStore
import dev.healthlog.android.services.ai.CoachServerService
import dev.healthlog.android.services.personalrecords.PersonalRecordsDerivedSourceLive
import dev.healthlog.android.services.personalrecords.PersonalRecordsSparklineProviderLive
import dev.healthlog.android.util.ProfileTimeZoneBox
import dev.healthlog.android.util.Task
import dev.healthlog.android.util.UserDefaults
import kotlinx.coroutines.Job
import kotlinx.serialization.Serializable

/**
 * The repositories and stores behind the start page, Insights, the coach, the
 * reports and the records. iOS keeps them side by side in the container. Here
 * they stand together, so the container names one of them.
 */
class OverviewArea(
    private val api: APIClient,
    swr: SWRCoordinator,
    outbox: OutboxQueue,
    private val defaults: UserDefaults,
    measurementsRepo: MeasurementsRepository,
    ownerIDProvider: () -> String?,
    authenticatedSessionRegistry: AuthenticatedSessionLeaseRegistry,
    /** The switch of the coach opens and closes its module, and a part of a report goes with its area. */
    private val moduleGate: ModuleGate,
    /** What the account may do with AI. The module gate fills it. */
    val aiCapabilityGate: AICapabilityGate,
    /** Whether the person agreed on this phone that the provider of the account may write the briefing. What the server reports about AI does not answer that. */
    briefingConsent: () -> Boolean,
    /** The coach had the server make a reminder to measure. */
    reloadReminders: suspend () -> Unit,
    /** The open conversation with the coach, over the end of the process. */
    coachChatStore: CoachChatStore,
    isOwnRecord: () -> Boolean,
) {
    val dashboardRepo = DashboardRepository(api)
    val dailyDigestRepo = DailyDigestRepository(api)
    val analyticsRepo = AnalyticsRepository(api)
    val insightsRepo = InsightsRepository(api)
    val insightsLayoutRepo = InsightsLayoutRepository(api = api, outbox = outbox)
    val sleepNightRepo = SleepNightRepository(api)
    val sleepInsightsRepo = SleepInsightsRepository(api)
    val intradayVitalRepo = IntradayVitalRepository(api)
    val timelineRepo = TimelineRepository(api)
    val lifeEventsRepo = LifeEventsRepository(api)
    val bloodPressureWeekRepo = BloodPressureWeekRepository(api)
    val coachService = CoachServerService(api)
    val coachAboutMeRepo = CoachAboutMeRepository(api = api, outbox = outbox)
    val consentReceiptRepo = ConsentReceiptRepository(api)
    val serverCapabilitiesRepo = ServerCapabilitiesRepository(api)
    val doctorReport = DoctorReportService(api)
    val healthRecordExporter = HealthRecordExporter(api)

    val dashboardLayoutStore = DashboardLayoutStore(dashboardRepo, swr = swr, defaults = defaults)
    val dashboardStore = DashboardStore(
        dashboardRepo,
        swr = swr,
        authenticatedSessionRegistry = authenticatedSessionRegistry,
        userIDProvider = ownerIDProvider,
    )
    val dailyDigestStore = DailyDigestStore(dailyDigestRepo, defaults = defaults)
    val dailyBriefingStore = DailyBriefingStore(insightsRepo, swr = swr)
    val healthScoreStore = HealthScoreStore(analyticsRepo, swr = swr)
    val dismissedHintsStore = DismissedHintsStore(DismissedHintsRepository(api), userID = ownerIDProvider, defaults = defaults)
    val clinicalSignalsStore = ClinicalSignalsStore(ClinicalSignalsRepository(api, swr = swr))
    val correlationsDiscoveryStore = CorrelationsDiscoveryStore(CorrelationsDiscoveryRepository(api, swr = swr), PatternsRepository(api))
    val derivedInsightsStore = DerivedInsightsStore(DerivedMetricsRepository(api, swr = swr))
    val ecgStore = EcgStore(EcgRepository(api, swr = swr))
    val insightsLayoutStore = InsightsLayoutStore(insightsLayoutRepo, defaults = defaults)
    private val intradayPulseRepo = IntradayPulseRepository(api)
    val intradayPulseStore = IntradayPulseStore(intradayPulseRepo)
    val narrativeStore = NarrativeStore(NarrativeRepository(api, swr = swr))
    val recoveryInsightsStore = RecoveryInsightsStore(RecoveryInsightsRepository(api, swr = swr))
    val rhythmEventsStore = RhythmEventsStore(RhythmEventsRepository(api, swr = swr))
    val sleepInsightsStore = SleepInsightsStore()
    val coachConversationHistoryStore = CoachConversationHistoryStore(CoachConversationHistoryRepository(api))
    val coachFactsStore = CoachFactsStore(CoachFactsRepository(api))
    val coachNudgeStore = CoachNudgeStore(coachService)
    val coachCadenceSuggestionsStore = CoachCadenceSuggestionsStore(CoachCadenceSuggestionsRepository(api), reloadReminders, defaults = defaults)
    val coachConversationStore = CoachConversationStore(
        service = coachService,
        persistence = coachChatStore,
        consentGate = briefingConsent,
        aiCapabilities = aiCapabilityGate.reader,
        userIDProvider = { ownerIDProvider() ?: CoachChatMessage.signedOutUserID },
        conversationIDDefaults = defaults,
        isOwnRecord = isOwnRecord,
        onSuggestion = coachCadenceSuggestionsStore::present,
    )
    val wellnessCardVisibilityStore = WellnessCardVisibilityStore(defaults)
    val aiCoachSettingsStore = AICoachSettingsStore(AICoachSettingsRepository(api), defaults = defaults, moduleGate = moduleGate)
    val shareLinkStore = makeShareLinkStore()
    val doctorReportStore = DoctorReportStore(doctorReport)
    val achievementsStore = AchievementsStore(AchievementsRepository(api))
    private val personalRecordsRepo = PersonalRecordsRepository(api)
    val personalRecordsStore = PersonalRecordsStore(
        personalRecordsRepo,
        derivedSource = PersonalRecordsDerivedSourceLive(measurementsRepo),
        sparklineProvider = PersonalRecordsSparklineProviderLive(measurementsRepo),
    )
    val celebrationCoordinator = CelebrationCoordinator()

    init {
        // From `AppContainer+AICapabilities.swift`: text of a model is neither asked for nor shown while the account may not have it.
        dailyBriefingStore.briefingAvailable = { aiCapabilityGate.isAvailable(AICapabilityKey.briefing) }
        dailyBriefingStore.consentGate = briefingConsent
        dailyBriefingStore.snapshotFetch = { dashboardRepo.snapshotBriefing() }
        dailyBriefingStore.profileTimeZoneProvider = { ProfileTimeZoneBox.shared.current }
        dashboardStore.profileTimeZoneProvider = { ProfileTimeZoneBox.shared.current }
        narrativeStore.modelNarrativeAvailable = { aiCapabilityGate.isAvailable(AICapabilityKey.periodNarrative) }
    }

    /** One for a page. */
    fun makeIntradayVitalStore(kind: IntradayVitalDTO.Kind) = IntradayVitalStore(kind = kind, repo = intradayVitalRepo)

    /** One for a visit to the page. */
    fun makeTimelineStore() = TimelineStore(
        repository = timelineRepo, preferences = TimelinePreferences(defaults), lifeEvents = TimelineLifeEvents(lifeEventsRepo),
    )

    /** One for a page: each visit begins with the saved profile, and not with what somebody chose last time and did not save. */
    fun makeReportSelectionStore() = ReportSelectionStore(
        capabilities = serverCapabilitiesRepo,
        profiles = ReportSelectionRepository(api),
        leafShown = { ReportLeafModule.isShown(it, modules = moduleGate.modules) },
    )

    /** One for a page. The scope it edits is the saved profile. */
    fun makeUnifiedSharingStore(form: UnifiedSharingStore.OutputForm? = null) = UnifiedSharingStore(profile = makeReportSelectionStore(), form = form)

    /** One for a page that makes a new link. */
    fun makeShareLinkStore() = ShareLinkStore(ShareLinkRepository(api), capabilities = serverCapabilitiesRepo)

    /** One for a page: a name typed there lives as long as the field. */
    fun makeReportPracticeNameStore() = ReportPracticeNameStore(lastPracticeName = { api.lastReportPracticeName() })

    /** What the page hands to `produce`. */
    fun outputContext(
        locale: String,
        isBackendReachable: Boolean,
        /** Of the page, so a new link is forgotten with it. */
        linkStore: ShareLinkStore = shareLinkStore,
    ) = OutputContext(
        exportStore = healthRecordExporter,
        reportStore = doctorReportStore,
        linkStore = linkStore,
        locale = locale,
        isBackendReachable = isBackendReachable,
    )

    private var dailyReload: Job? = null

    /**
     * The day and its briefing, each when it is old enough. In a task of its
     * own: a new pass ends the waiting, not the read. The sign-out ends the read.
     */
    suspend fun reloadDaily() {
        val task = dailyReload?.takeIf { it.isActive } ?: Task {
            dailyDigestStore.refreshIfStale()
            dailyBriefingStore.refreshIfStale()
        }.also { dailyReload = it }
        task.join()
    }

    fun cancelDailyReload() {
        dailyReload?.cancel()
        dailyReload = null
    }

    /** Files that were shared. All of them at the sign-out, else what is a day old. */
    fun sweepReportFiles(all: Boolean = false) {
        DoctorReportTmpSweeper.sweep(ReportFiles.directory, ttl = if (all) 0.0 else DoctorReportTmpSweeper.defaultTTL)
    }

    /** What the repositories keep in memory belongs to the account as well. */
    fun invalidateCaches() {
        insightsLayoutRepo.invalidateCache()
        sleepNightRepo.invalidateCache()
        sleepInsightsRepo.invalidateCache()
        intradayPulseRepo.invalidateCache()
        intradayVitalRepo.invalidateCache()
        personalRecordsRepo.invalidateCache()
    }

    val offersCoach: Boolean
        get() = aiCapabilityGate.offersEntryPoint(AICapabilityKey.coach)

    val logoutClearables: List<LogoutClearable>
        get() = listOf(
            dashboardStore, dashboardLayoutStore, dailyDigestStore, dailyBriefingStore, healthScoreStore,
            dismissedHintsStore, clinicalSignalsStore,
            correlationsDiscoveryStore, derivedInsightsStore, ecgStore, insightsLayoutStore, intradayPulseStore, narrativeStore,
            recoveryInsightsStore, rhythmEventsStore, sleepInsightsStore, coachConversationHistoryStore, coachFactsStore, coachNudgeStore,
            coachCadenceSuggestionsStore, coachConversationStore, wellnessCardVisibilityStore, aiCoachSettingsStore, shareLinkStore, doctorReportStore, achievementsStore, personalRecordsStore, celebrationCoordinator,
        )
}

/** What the last report was made for, from the same answer as the settings. */
@Serializable
internal data class AuthMeReportPractice(val lastReportPracticeName: String? = null)

private suspend fun APIClientProtocol.lastReportPracticeName(): String? = send(APIRequest.get<AuthMeReportPractice>("/api/auth/me")).lastReportPracticeName

// inlined: wireAICapabilityGates: the initialiser of OverviewArea
