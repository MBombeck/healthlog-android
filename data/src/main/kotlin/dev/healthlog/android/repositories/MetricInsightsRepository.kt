package dev.healthlog.android.repositories

import dev.healthlog.android.cache.BerlinDayKey
import dev.healthlog.android.cache.CacheKey
import dev.healthlog.android.cache.SWRCoordinator
import dev.healthlog.android.models.AIEvidenceBlock
import dev.healthlog.android.models.AIInsightResponse
import dev.healthlog.android.models.AnalyticsRangeTrend
import dev.healthlog.android.models.MetricKind
import dev.healthlog.android.models.MetricSummary
import dev.healthlog.android.services.APIClientProtocol
import dev.healthlog.android.services.APIRequest
import dev.healthlog.android.services.HLLog
import dev.healthlog.android.util.HLError
import dev.healthlog.android.util.HandWrittenCodable
import dev.healthlog.android.util.KeyedDecodingContainer
import dev.healthlog.android.util.KeyedEncodingContainer
import dev.healthlog.android.util.KnownServerVersion
import dev.healthlog.android.util.ProfileTimeZoneBox
import dev.healthlog.android.util.trimmingWhitespacesAndNewlines
import dev.healthlog.android.util.tryOrNull
import java.time.Instant
import java.time.ZoneId
import kotlinx.serialization.Serializable

/** What the server says about one metric beside its readings: the daily assessment and the change of a window. */
class MetricInsightsRepository(
    private val api: APIClientProtocol,
    /** Null: no question. False: nothing is asked. */
    private val consentGate: (suspend () -> Boolean)? = null,
    private val swr: SWRCoordinator? = null,
    /** The server of today resolves the consent itself. */
    private val serverResolvesConsent: () -> Boolean = { false },
    /** Whether text written by a model may be shown and stored. */
    private val statusTextAvailable: () -> Boolean = { true },
    private val timeZone: () -> ZoneId = { ProfileTimeZoneBox.shared.current },
    /** A page that shows the assessment was opened. */
    private val onPage: () -> Unit = {},
) {
    private enum class CachePolicy { cacheReadyText, bypass }

    /** Null when the metric has no assessment, or the person did not agree. */
    suspend fun fetch(metric: MetricKind, locale: String): MetricStatusDTO? {
        if (statusRequest(metric, locale) == null) return null
        if (consentGate != null && !serverResolvesConsent() && !consentGate.invoke()) {
            HLLog.api.info("MetricInsights.fetch gated by AI consent, skipped for ${metric.rawValue}")
            return null
        }
        return read(metric, locale, CachePolicy.cacheReadyText)
    }

    /** The page of the metric. It only reads what the server wrote anyway, so it asks for no consent. */
    suspend fun fetchAssessment(metric: MetricKind, locale: String): MetricStatusDTO? {
        onPage()
        return read(metric, locale, CachePolicy.cacheReadyText)
    }

    /** Once more while the server still writes. Never stored. */
    suspend fun pollAssessment(metric: MetricKind, locale: String): MetricStatusDTO? = read(metric, locale, CachePolicy.bypass)

    /** Only a finished text is stored. */
    suspend fun cacheReadyAssessment(metric: MetricKind, locale: String, dto: MetricStatusDTO) {
        if (swr == null || !dto.hasReadyText || !dto.hasProvider || !statusTextAvailable()) return
        swr.writeThrough(key(metric, locale), dto)
    }

    private fun key(metric: MetricKind, locale: String) = CacheKey.InsightStatus(metric, locale, BerlinDayKey.string(timeZone = timeZone()))

    private suspend fun read(metric: MetricKind, locale: String, cachePolicy: CachePolicy): MetricStatusDTO? {
        val req = statusRequest(metric, locale) ?: return null
        try {
            if (cachePolicy == CachePolicy.cacheReadyText && statusTextAvailable() && swr != null) {
                val cached = swr.peek<MetricStatusDTO>(key(metric, locale))?.value
                if (cached != null && cached.hasReadyText && cached.hasProvider) return cached
                return api.send(req).also { cacheReadyAssessment(metric, locale, it) }
            }
            return api.send(req)
        } catch (error: HLError.Server) {
            // 404: an older server. 422: it does not know the metric. Both mean that there is none.
            if (error.status == 404 || error.status == 422) return null
            throw error
        }
    }

    /** The mean of a window against the one before. Decoration: a failure means that there is none. */
    suspend fun rangeTrend(metric: MetricKind, windowDays: Int): AnalyticsRangeTrend? {
        val (type, range) = rangeQuery(metric, windowDays) ?: return null
        return tryOrNull { api.send(APIRequest.get<AnalyticsRangeTrend>("/api/analytics/range", query = listOf("type" to type, "range" to range))) }
            .also { if (it == null) HLLog.api.info("MetricInsights.rangeTrend best-effort drop for ${metric.rawValue}") }
    }

    /** The slopes and the mean of a year ago. Decoration as well. */
    suspend fun summary(metric: MetricKind): MetricSummary? {
        val key = summariesKey(metric) ?: return null
        return tryOrNull { comprehensiveDigest().digest?.summaries?.get(key) }
    }

    /** The row the Insights overview keeps, so a metric page asks for it once. */
    internal suspend fun comprehensiveDigest(): AIInsightResponse {
        suspend fun fetch() = api.send(APIRequest.get<AIInsightResponse>("/api/insights/comprehensive"))
        return swr?.fetchCachingFirst(CacheKey.InsightsComprehensive) { fetch() } ?: fetch()
    }

    companion object {
        /** Null where the page works the change out itself: a window or a metric the route has none for. */
        internal fun rangeQuery(metric: MetricKind, windowDays: Int): Pair<String, String>? {
            val type = summariesKeyTable[metric] ?: return null
            val range = when (windowDays) {
                7 -> "7d"
                30 -> "30d"
                365 -> "1y"
                else -> return null
            }
            return type to range
        }

        internal fun summariesKey(metric: MetricKind): String? = summariesKeyTable[metric]

        private val summariesKeyTable: Map<MetricKind, String> = mapOf(
            MetricKind.weight to "WEIGHT",
            MetricKind.bloodPressure to "BLOOD_PRESSURE_SYS",
            MetricKind.pulse to "PULSE",
            MetricKind.glucose to "BLOOD_GLUCOSE",
            MetricKind.bodyFat to "BODY_FAT",
            MetricKind.bodyTemperature to "BODY_TEMPERATURE",
            MetricKind.spo2 to "OXYGEN_SATURATION",
            MetricKind.bodyWater to "TOTAL_BODY_WATER",
            MetricKind.boneMass to "BONE_MASS",
            MetricKind.restingHeartRate to "RESTING_HEART_RATE",
            MetricKind.hrv to "HEART_RATE_VARIABILITY",
            MetricKind.vo2Max to "VO2_MAX",
        )

        /** Four metrics have a route of their own, the others share one. */
        internal fun statusRequest(metric: MetricKind, locale: String): APIRequest<MetricStatusDTO>? {
            dedicatedStatusPathTable[metric]?.let { return APIRequest.get<MetricStatusDTO>(it, query = listOf("locale" to locale)) }
            (metricStatusIDTable[metric] ?: hrvRMSSDStatusID(metric))?.let {
                return APIRequest.get<MetricStatusDTO>("/api/insights/metric-status", query = listOf("metric" to it, "locale" to locale))
            }
            return null
        }

        /** The first server that writes its one text about the variability on the measure the account has. */
        internal const val hrvRMSSDAssessmentMinimumServerVersion = "1.50.1"

        /** An older server writes it about SDNN. The RMSSD page then shows none rather than one about the other measure. */
        private fun hrvRMSSDStatusID(metric: MetricKind): String? =
            metricStatusIDTable[MetricKind.hrv].takeIf { metric == MetricKind.hrvRMSSD && KnownServerVersion.isAtLeast(hrvRMSSDAssessmentMinimumServerVersion) }

        private val dedicatedStatusPathTable: Map<MetricKind, String> = mapOf(
            MetricKind.bloodPressure to "/api/insights/blood-pressure-status",
            MetricKind.weight to "/api/insights/weight-status",
            MetricKind.pulse to "/api/insights/pulse-status",
            MetricKind.bmi to "/api/insights/bmi-status",
        )

        /** The server refuses any other id. */
        internal val metricStatusIDTable: Map<MetricKind, String> = mapOf(
            MetricKind.spo2 to "OXYGEN_SATURATION",
            MetricKind.bodyTemperature to "BODY_TEMPERATURE",
            MetricKind.respiratoryRate to "RESPIRATORY_RATE",
            MetricKind.skinTemperature to "SKIN_TEMPERATURE",
            MetricKind.glucose to "BLOOD_GLUCOSE",
            MetricKind.restingHeartRate to "RESTING_HEART_RATE",
            MetricKind.hrv to "HEART_RATE_VARIABILITY",
            MetricKind.walkingHeartRate to "WALKING_HEART_RATE_AVERAGE",
            MetricKind.pulseWaveVelocity to "PULSE_WAVE_VELOCITY",
            MetricKind.vascularAge to "VASCULAR_AGE",
            MetricKind.activeEnergy to "ACTIVE_ENERGY",
            MetricKind.flightsClimbed to "FLIGHTS_CLIMBED",
            MetricKind.distanceWalkingRunning to "WALKING_RUNNING_DISTANCE",
            MetricKind.timeInDaylight to "TIME_IN_DAYLIGHT",
            MetricKind.bodyWater to "TOTAL_BODY_WATER",
            MetricKind.boneMass to "BONE_MASS",
            MetricKind.fatFreeMass to "FAT_FREE_MASS",
            MetricKind.fatMass to "FAT_MASS",
            MetricKind.muscleMass to "MUSCLE_MASS",
            MetricKind.leanBodyMass to "LEAN_BODY_MASS",
            MetricKind.visceralFat to "VISCERAL_FAT",
            MetricKind.walkingSpeed to "WALKING_SPEED",
            MetricKind.walkingAsymmetry to "WALKING_ASYMMETRY",
            MetricKind.walkingDoubleSupport to "WALKING_DOUBLE_SUPPORT",
            MetricKind.walkingSteadiness to "WALKING_STEADINESS",
            MetricKind.walkingStepLength to "WALKING_STEP_LENGTH",
            MetricKind.audioExposureEnvironment to "AUDIO_EXPOSURE_ENV",
            MetricKind.audioExposureHeadphone to "AUDIO_EXPOSURE_HEADPHONE",
            MetricKind.sleep to "SLEEP_DURATION",
            MetricKind.vo2Max to "VO2_MAX",
            MetricKind.steps to "STEPS",
            MetricKind.stairAscentSpeed to "STAIR_ASCENT_SPEED",
            MetricKind.stairDescentSpeed to "STAIR_DESCENT_SPEED",
            MetricKind.sixMinuteWalk to "SIX_MINUTE_WALK_DISTANCE",
            MetricKind.cardioRecovery to "CARDIO_RECOVERY",
            MetricKind.dayStrain to "DAY_STRAIN",
            MetricKind.energyExpenditureKJ to "ENERGY_EXPENDITURE_KJ",
            MetricKind.averageHeartRate to "AVERAGE_HEART_RATE",
            MetricKind.maxHeartRate to "MAX_HEART_RATE",
            MetricKind.painNRS to "PAIN_NRS",
            MetricKind.gripStrength to "GRIP_STRENGTH",
            MetricKind.waistCircumference to "WAIST_CIRCUMFERENCE",
            MetricKind.waistToHeight to "WAIST_TO_HEIGHT",
        )
    }
}

/** The assessment of one metric, or that it is still being written. */
@Serializable(with = MetricStatusDTO.Serializer::class)
data class MetricStatusDTO(
    val hasProvider: Boolean,
    val text: String?,
    val cached: Boolean,
    val updatedAt: Instant?,
    /** No text yet, the server writes one. */
    val preparing: Boolean = false,
    /** An old text, and a new one on its way. */
    val revalidating: Boolean = false,
    /** Too few readings for one. Nothing to wait for. */
    val insufficient: Boolean = false,
) {
    val hasReadyText: Boolean
        get() = !text?.trimmingWhitespacesAndNewlines().isNullOrEmpty()

    /** Worth asking again in a moment. */
    val isPreparing: Boolean
        get() = when {
            !hasProvider || insufficient -> false
            hasReadyText -> revalidating
            else -> preparing || revalidating
        }

    /** Nothing in it may make it unreadable: the server is newer than the app. */
    internal object Serializer : HandWrittenCodable<MetricStatusDTO>("MetricStatusDTO") {
        override fun init(c: KeyedDecodingContainer) = MetricStatusDTO(
            hasProvider = tryOrNull { c.decodeIfPresent<Boolean>("hasProvider") } ?: true,
            // Written by a model, like the briefing.
            text = AIEvidenceBlock.stripped(tryOrNull { c.decodeIfPresent<String>("text") }),
            cached = tryOrNull { c.decodeIfPresent<Boolean>("cached") } ?: false,
            updatedAt = tryOrNull { c.decodeDateIfPresent("updatedAt") },
            preparing = tryOrNull { c.decodeIfPresent<Boolean>("preparing") } ?: false,
            revalidating = tryOrNull { c.decodeIfPresent<Boolean>("revalidating") } ?: false,
            insufficient = tryOrNull { c.decodeIfPresent<Boolean>("insufficient") } ?: false,
        )

        override fun encode(value: MetricStatusDTO, c: KeyedEncodingContainer) {
            c.encode(value.hasProvider, "hasProvider")
            c.encodeIfPresent(value.text, "text")
            c.encode(value.cached, "cached")
            value.updatedAt?.let { c.encodeDate(it, "updatedAt") }
            c.encode(value.preparing, "preparing")
            c.encode(value.revalidating, "revalidating")
            c.encode(value.insufficient, "insufficient")
        }
    }
}
