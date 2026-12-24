package dev.healthlog.android.repositories

import dev.healthlog.android.models.AIInsightResponse
import dev.healthlog.android.models.Achievement
import dev.healthlog.android.models.AnalyticsHealthScoreEnvelope
import dev.healthlog.android.models.CorrelationFinding
import dev.healthlog.android.models.DashboardSnapshotBriefing
import dev.healthlog.android.models.DashboardSummary
import dev.healthlog.android.models.DashboardWidgetLayout
import dev.healthlog.android.models.EmptyPayload
import dev.healthlog.android.models.HealthScore
import dev.healthlog.android.models.HealthScorePillarReport
import dev.healthlog.android.models.HeroItemKind
import dev.healthlog.android.models.Insight
import dev.healthlog.android.models.ScoreHistoryEnvelope
import dev.healthlog.android.models.ServerFeatureKey
import dev.healthlog.android.models.ServerFeatureKeys
import dev.healthlog.android.services.APIClientProtocol
import dev.healthlog.android.services.APIRequest
import dev.healthlog.android.services.HTTPMethod
import dev.healthlog.android.util.DataChangeEpoch
import dev.healthlog.android.util.HLClock
import dev.healthlog.android.util.HLError
import dev.healthlog.android.util.encodeJSON
import dev.healthlog.android.util.localized
import dev.healthlog.android.util.timeIntervalSince
import dev.healthlog.android.util.value
import java.lang.ref.WeakReference
import java.time.Instant
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable

/** The home page: its tiles, the snapshot with the briefing, and the layout. */
class DashboardRepository(
    private val api: APIClientProtocol,
    private val heroItemKindsDeclared: () -> Boolean = { ServerFeatureKeys.isOpen(ServerFeatureKey.dashboardHeroItemKindsDeclared) },
    private val featureKeys: () -> String? = { ServerFeatureKeys.storedValue() },
) {
    /** The state the next save names as the one it was made from. */
    @Volatile
    private var widgetLayoutToken: String? = null

    fun currentWidgetLayoutToken(): String? = widgetLayoutToken

    suspend fun summary(): DashboardSummary = api.send(APIRequest.get<DashboardSummary>("/api/dashboard/summary"))

    suspend fun snapshotBriefing(): DashboardSnapshotBriefing = DashboardSnapshotFlight.shared.read(api, `for` = DashboardSnapshotFlight.Reader.briefing)

    suspend fun widgetLayout(): DashboardWidgetLayout =
        api.send(APIRequest.get<DashboardWidgetLayout>("/api/dashboard/widgets")).also { widgetLayoutToken = it.updatedAt }

    /** Takes the place of the whole layout. After a conflict it is sent once more with the new token. */
    suspend fun setWidgetLayout(layout: DashboardWidgetLayout): DashboardWidgetLayout = withOptimisticConflictRetry(
        conflictCode = OptimisticConflictCode.dashboardLayout,
        token = widgetLayoutToken,
        write = { token ->
            // The save names the kinds this app knows, so the server leaves the switches of the others alone.
            val headers = if (heroItemKindsDeclared()) {
                mapOf(HeroItemKind.declaredHeader to HeroItemKind.declaredHeaderValue(featureKeys()))
            } else {
                emptyMap()
            }
            val request = APIRequest<DashboardWidgetLayout>(
                method = HTTPMethod.put,
                path = "/api/dashboard/widgets",
                body = encodeJSON(OptimisticWriteBody(layout, baseUpdatedAt = token)),
                extraHeaders = headers,
            )
            api.send(request).also { widgetLayoutToken = it.updatedAt }
        },
        reread = { widgetLayout().updatedAt },
    )

    /** Back to the layout of the server, which it works out anew. The answer carries a token. */
    suspend fun resetWidgetLayout() {
        widgetLayoutToken = api.send(APIRequest.delete<DashboardWidgetLayout>("/api/dashboard/widgets")).updatedAt
    }
}

/** What a model wrote about the readings, and what the server worked out beside it. */
class InsightsRepository(internal val api: APIClientProtocol, internal val now: () -> Instant = { HLClock.now() }) {
    /** Until then nothing is written: the server said that it is enough. */
    @Volatile
    internal var generateHeldUntil: Instant? = null

    @Volatile
    internal var generateInFlight: Deferred<AIInsightResponse>? = null
    internal val tasks = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    /** For tests: how many callers waited for a request of somebody else. */
    @Volatile
    internal var generateJoinCount = 0

    suspend fun cards(): List<Insight> = api.send(APIRequest.get<List<Insight>>("/api/insights/cards"))

    suspend fun comprehensive(): AIInsightResponse = api.send(APIRequest.get<AIInsightResponse>("/api/insights/comprehensive"))

    suspend fun correlations(): List<CorrelationFinding> = api.send(APIRequest.get<List<CorrelationFinding>>("/api/insights/correlations"))

    /** Thumbs up or down on a recommendation. */
    suspend fun submitFeedback(recommendationId: String, helpful: Boolean, freeText: String? = null) {
        val body = FeedbackBody(recommendationId, helpful, freeText)
        api.sendVoid(APIRequest.post<EmptyPayload, FeedbackBody>("/api/insights/feedback", body = body))
    }

    @Serializable
    private data class FeedbackBody(val recommendationId: String, val helpful: Boolean, val freeText: String? = null)
}

/** The health score with its parts and its course. */
class AnalyticsRepository(internal val api: APIClientProtocol) {
    /** Without a score it says why: the server is still counting, or there are too few readings. */
    suspend fun healthScore(): HealthScore {
        val snapshot = DashboardSnapshotFlight.shared.read(api, `for` = DashboardSnapshotFlight.Reader.healthScore)
        snapshot.healthScore?.let { return it }
        if (snapshot.rollupsWarming) throw HLError.Server(200, code = "health_score_warming", message = localized("healthScore.warming"))
        throw HLError.Server(200, code = "no_health_score", message = localized("Not enough data for your Health Score yet."))
    }

    /** From `HealthScorePillarReport.swift`. */
    suspend fun healthScorePillars(): HealthScorePillarReport? =
        api.send(APIRequest.get<AnalyticsHealthScoreEnvelope>("/api/analytics")).healthScore

    /** From `HealthScorePillarReport.swift`: the score of each day, oldest first. */
    suspend fun healthScoreHistory(days: Int): List<Double> = api.send(
        APIRequest.get<ScoreHistoryEnvelope>("/api/insights/score-history", query = listOf("score" to "HEALTH_SCORE", "days" to "$days")),
    ).values
}

class AchievementsRepository(private val api: APIClientProtocol) {
    /** `format=ios` is the name of the shape, not of the phone. It leaves out the points. */
    suspend fun list(): List<Achievement> =
        api.send(APIRequest.get<List<Achievement>>("/api/gamification/achievements", query = listOf("format" to "ios"))).map { it.resolvingPoints() }
}

/**
 * One snapshot for everybody who asks while it is on its way: the score and
 * the briefing read the same answer. It serves the other reader of the same
 * opening for a few seconds; who asks a second time wants a new one.
 */
class DashboardSnapshotFlight(dispatcher: CoroutineDispatcher = Dispatchers.Default) {
    enum class Reader { briefing, healthScore }

    /** The client is held weakly and compared by itself: an answer never serves another account. */
    private class Flight(val client: WeakReference<APIClientProtocol>, val epoch: Int, val task: Deferred<DashboardSnapshotBriefing>)
    private class Answer(
        val reader: Reader,
        val client: WeakReference<APIClientProtocol>,
        val epoch: Int,
        val at: Instant,
        val value: DashboardSnapshotBriefing,
    )

    private val isolation = dispatcher.limitedParallelism(1)
    private val tasks = CoroutineScope(SupervisorJob() + isolation)
    private var flight: Flight? = null
    private var last: Answer? = null

    suspend fun read(api: APIClientProtocol, `for`: Reader): DashboardSnapshotBriefing = withContext(isolation) {
        val epoch = DataChangeEpoch.current
        flight?.takeIf { it.client.get() === api && it.epoch == epoch }?.let { return@withContext it.task.value() }
        last?.takeIf { answer ->
            answer.reader != `for` && answer.client.get() === api && answer.epoch == epoch &&
                HLClock.now().timeIntervalSince(answer.at) < shareWindow
        }?.let { return@withContext it.value }
        val task = tasks.async { api.send(APIRequest.get<DashboardSnapshotBriefing>("/api/dashboard/snapshot")) }
        val client = WeakReference(api)
        flight = Flight(client, epoch, task)
        val value = try {
            task.value()
        } finally {
            if (flight?.task === task) flight = null
        }
        last = Answer(`for`, client, epoch, at = HLClock.now(), value = value)
        value
    }

    companion object {
        val shared = DashboardSnapshotFlight()

        /** Seconds. */
        const val shareWindow = 5.0
    }
}

// omitted: AIProviderRepository, config, UpdateResponse, updated: the provider of the account, with the AI settings
// omitted: SettingsRepository, profile, authMeAvatarURL, patchProfile, healthKitConfig, updateHealthKit: the account, with the settings
// omitted: ProfilePatch, displayName, dateOfBirth, gender, heightCm, locale, moodReminderEnabled, fullName, insurerName: the account, with the settings
// omitted: insuranceNumber, insurerIkNumber, timeFormat, dateFormat, insuranceNumberCountry, insuranceGroupNumber: the account, with the settings
// omitted: touchesInsuranceNumber, isEmpty, update: the account, with the settings
