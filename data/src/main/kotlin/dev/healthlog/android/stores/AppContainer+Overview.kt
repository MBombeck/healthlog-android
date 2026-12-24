package dev.healthlog.android.stores

import dev.healthlog.android.cache.SWRCoordinator
import dev.healthlog.android.models.AICapabilityKey
import dev.healthlog.android.models.IntradayVitalDTO
import dev.healthlog.android.repositories.AICoachSettingsRepository
import dev.healthlog.android.repositories.AchievementsRepository
import dev.healthlog.android.repositories.AnalyticsRepository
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
import dev.healthlog.android.repositories.recent
import dev.healthlog.android.services.AIConsentStore
import dev.healthlog.android.services.APIClient
import dev.healthlog.android.services.APIClientProtocol
import dev.healthlog.android.services.APIRequest
import dev.healthlog.android.services.AuthenticatedSessionLeaseRegistry
import dev.healthlog.android.services.DoctorReportService
import dev.healthlog.android.services.DoctorReportTmpSweeper
import dev.healthlog.android.services.HealthRecordExporter
import dev.healthlog.android.services.KeychainStoring
import dev.healthlog.android.services.ReportFiles
import dev.healthlog.android.services.ai.CoachServerService
import dev.healthlog.android.services.personalrecords.PersonalRecordsDerivedSourceLive
import dev.healthlog.android.services.personalrecords.PersonalRecordsSparklineProviderLive
import dev.healthlog.android.util.ProfileTimeZoneBox
import dev.healthlog.android.util.UserDefaults
import kotlinx.serialization.Serializable

/**
 * The repositories and stores behind the start page, Insights, the coach, the
 * reports and the records. iOS keeps them side by side in the container. Here
 * they stand together, so the container names one of them.
 */
class OverviewArea(
    api: APIClient,
    swr: SWRCoordinator,
    outbox: OutboxQueue,
    keychain: KeychainStoring,
    private val defaults: UserDefaults,
    measurementsRepo: MeasurementsRepository,
    ownerIDProvider: () -> String?,
    authenticatedSessionRegistry: AuthenticatedSessionLeaseRegistry,
    /** The switch of the coach opens and closes its module. */
    moduleGate: ModuleGate,
    /** Whether the server may be asked for what a model writes. */
    aiConsent: () -> Boolean,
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
    val coachService = CoachServerService(api)
    val coachAboutMeRepo = CoachAboutMeRepository(api = api, outbox = outbox)
    val consentReceiptRepo = ConsentReceiptRepository(api)
    val serverCapabilitiesRepo = ServerCapabilitiesRepository(api)
    val doctorReport = DoctorReportService(api)
    val healthRecordExporter = HealthRecordExporter(api)

    /** What the account may do with AI. The module gate fills it. */
    val aiCapabilityGate = AICapabilityGate()
    val aiConsentStore = AIConsentStore(keychain, defaults = defaults)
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
    val recoveryInsightsStore = RecoveryInsightsStore(RecoveryInsightsRepository(api, swr = swr), readings = { measurementsRepo.recent(kind = it) })
    val rhythmEventsStore = RhythmEventsStore(RhythmEventsRepository(api, swr = swr))
    val sleepInsightsStore = SleepInsightsStore()
    val coachConversationHistoryStore = CoachConversationHistoryStore(CoachConversationHistoryRepository(api))
    val coachFactsStore = CoachFactsStore(CoachFactsRepository(api))
    val coachNudgeStore = CoachNudgeStore(coachService)
    val coachCadenceSuggestionsStore = CoachCadenceSuggestionsStore(CoachCadenceSuggestionsRepository(api), defaults = defaults)
    val aiCoachSettingsStore = AICoachSettingsStore(AICoachSettingsRepository(api), defaults = defaults, moduleGate = moduleGate)
    val shareLinkStore = ShareLinkStore(ShareLinkRepository(api), capabilities = serverCapabilitiesRepo)
    val reportSelectionStore = ReportSelectionStore(capabilities = serverCapabilitiesRepo, profiles = ReportSelectionRepository(api))
    val doctorReportStore = DoctorReportStore(doctorReport)
    val reportPracticeNameStore = ReportPracticeNameStore(lastPracticeName = { api.lastReportPracticeName() })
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
        dailyBriefingStore.consentGate = aiConsent
        dailyBriefingStore.snapshotFetch = { dashboardRepo.snapshotBriefing() }
        dailyBriefingStore.profileTimeZoneProvider = { ProfileTimeZoneBox.shared.current }
        dashboardStore.profileTimeZoneProvider = { ProfileTimeZoneBox.shared.current }
        narrativeStore.modelNarrativeAvailable = { aiCapabilityGate.isAvailable(AICapabilityKey.periodNarrative) }
    }

    /** One for a page. */
    fun makeIntradayVitalStore(kind: IntradayVitalDTO.Kind) = IntradayVitalStore(kind = kind, repo = intradayVitalRepo)

    /** One for a visit to the page. */
    fun makeTimelineStore() = TimelineStore(repository = timelineRepo, preferences = TimelinePreferences(defaults))

    /** One for a page. The scope it edits is the saved profile, which every page shares. */
    fun makeUnifiedSharingStore(form: UnifiedSharingStore.OutputForm? = null) = UnifiedSharingStore(profile = reportSelectionStore, form = form)

    /** What the page hands to `produce`. */
    fun outputContext(locale: String, isBackendReachable: Boolean) = OutputContext(
        exportStore = healthRecordExporter,
        reportStore = doctorReportStore,
        linkStore = shareLinkStore,
        locale = locale,
        isBackendReachable = isBackendReachable,
    )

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
            aiCapabilityGate, aiConsentStore, dashboardStore, dashboardLayoutStore, dailyDigestStore, dailyBriefingStore, healthScoreStore,
            dismissedHintsStore, clinicalSignalsStore,
            correlationsDiscoveryStore, derivedInsightsStore, ecgStore, insightsLayoutStore, intradayPulseStore, narrativeStore,
            recoveryInsightsStore, rhythmEventsStore, sleepInsightsStore, coachConversationHistoryStore, coachFactsStore, coachNudgeStore,
            coachCadenceSuggestionsStore, aiCoachSettingsStore, shareLinkStore, reportSelectionStore, doctorReportStore, reportPracticeNameStore,
            achievementsStore, personalRecordsStore, celebrationCoordinator,
        )
}

/** What the last report was made for, from the same answer as the settings. */
@Serializable
internal data class AuthMeReportPractice(val lastReportPracticeName: String? = null)

private suspend fun APIClientProtocol.lastReportPracticeName(): String? = send(APIRequest.get<AuthMeReportPractice>("/api/auth/me")).lastReportPracticeName

// inlined: wireAICapabilityGates: the initialiser of OverviewArea
