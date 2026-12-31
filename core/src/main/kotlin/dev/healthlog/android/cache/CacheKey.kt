package dev.healthlog.android.cache

import dev.healthlog.android.models.MetricKind
import dev.healthlog.android.util.AppLanguage
import dev.healthlog.android.util.sha256Hex

/**
 * What a stored answer is about. [canonicalString] is the text its row is
 * found by and must not change: a new text makes every row of the old one lost.
 *
 * A `day` is a calendar day in the zone of the account or in Berlin, so a new
 * day never finds yesterday's row.
 */
sealed class CacheKey(
    val canonicalString: String,
    /** Seconds a row counts as fresh. */
    val staleAfter: Double,
) {
    data class DashboardSummary(val day: String) : CacheKey("dashboardSummary:$day", 45.0)
    data object HealthScore : CacheKey("healthScore", 60.0)
    data object InsightsComprehensive : CacheKey("insightsComprehensive", 60.0)
    data object InsightsCards : CacheKey("insightsCards", 60.0)
    data object Correlations : CacheKey("correlations", 5.0 * 60)
    data class MeasurementsRecent(val limit: Int) : CacheKey("measurementsRecent:$limit", 45.0)

    /** The newest page of one kind. In the page of all kinds a frequent one pushes the others out. */
    data class MeasurementsRecentKind(val type: String, val limit: Int) : CacheKey("measurementsRecentKind:$type:$limit", 45.0)
    data class MeasurementSeries(val kind: MetricKind, val days: Int) : CacheKey("measurementSeries:${kind.rawValue}:$days", 30.0)

    /**
     * The summaries of every kind: how many readings, the latest one, the averages. One row for everyone who reads
     * them, so Insights asks once. `v2`: a row without the latest value must not be served.
     */
    data object MeasurementAvailability : CacheKey("measurementAvailability.v2", 5.0 * 60)
    data object MedicationsList : CacheKey("medicationsList", 60.0)
    data class MedicationsTodayIntakes(val day: String) : CacheKey("medicationsTodayIntakes:$day", 30.0)
    data class MedicationsCompliance(val days: Int) : CacheKey("medicationsCompliance:$days", 5.0 * 60)
    data class MoodEntries(val days: Int) : CacheKey("moodEntries:$days", 60.0)
    data object MoodInsights : CacheKey("moodInsights", 60.0)
    data class MoodInsightsWindow(val days: Int) : CacheKey("moodInsightsWindow:$days", 60.0)
    data object MoodDailySeries : CacheKey("moodDailySeries", 60.0)
    data object UserProfile : CacheKey("userProfile", 5.0 * 60)
    data object HkSyncConfig : CacheKey("hkSyncConfig", 5.0 * 60)
    data object NotificationsPreferences : CacheKey("notificationsPreferences", 5.0 * 60)
    data class MetricInsights(val kind: MetricKind, val locale: String) : CacheKey("metricInsights:${kind.rawValue}:$locale", 60.0)
    data class DailyBriefing(val day: String) : CacheKey("dailyBriefing:$day", oneDay)
    data object DashboardWidgetLayout : CacheKey("dashboardWidgetLayout", 5.0 * 60)

    /** The server writes the assessment once a day; the day in the key brings the next one. */
    data class InsightStatus(val kind: MetricKind, val locale: String, val day: String) :
        CacheKey("insightStatus:${kind.rawValue}:$locale:$day", oneDay)
    data object InsightsTargets : CacheKey("insightsTargets", 60.0)
    data object AiProviderConfig : CacheKey("aiProviderConfig", 5.0 * 60)
    data class RhythmEvents(val day: String) : CacheKey("rhythmEvents:$day", oneDay)

    /** The server scores a night when it arrives, often after the grid was first read that morning. So minutes, not a day. */
    data class DerivedMetric(val metric: String, val day: String) : CacheKey("derivedMetric:$metric:$day", 10.0 * 60)
    data class DerivedBatch(val token: String, val day: String) : CacheKey("derivedBatch:$token:$day", 10.0 * 60)
    data class InsightsNarrative(val period: String, val locale: String, val day: String) :
        CacheKey("insightsNarrative:$period:$locale:$day", oneDay)
    data class InsightsEcg(val day: String) : CacheKey("insightsEcg:$day", oneDay)
    data class InsightsHealthStatus(val day: String) : CacheKey("insightsHealthStatus:$day", oneDay)
    data class InsightsBreathingScreening(val day: String) : CacheKey("insightsBreathingScreening:$day", oneDay)
    data class InsightsLabsChanges(val day: String) : CacheKey("insightsLabsChanges:$day", oneDay)
    data class CycleCalendar(val from: String, val to: String, val day: String) : CacheKey("cycleCalendar:$from:$to:$day", 60.0)
    data class CycleCycles(val limit: Int) : CacheKey("cycleCycles:$limit", 5.0 * 60)
    data object CycleProfile : CacheKey("cycleProfile", 5.0 * 60)
    data object CycleCustomSymptoms : CacheKey("cycleCustomSymptoms", 5.0 * 60)
    data object CycleInsights : CacheKey("cycleInsights", 5.0 * 60)
    data object CycleVerdict : CacheKey("cycleVerdict", oneDay)
    data object MeasurementReminders : CacheKey("measurementReminders", 60.0)
    data object LabsResults : CacheKey("labsResults", 60.0)
    data object Biomarkers : CacheKey("biomarkers", 5.0 * 60)
    data object Allergies : CacheKey("allergies", 60.0)
    data object FamilyHistory : CacheKey("familyHistory", 60.0)
    data object Vaccinations : CacheKey("vaccinations", 60.0)
    data object VaccinationsLayout : CacheKey("vaccinationsLayout", 60.0)

    /** What the server offers to log as a side effect, in the language it was worded in. */
    data class SideEffectTaxonomy(val medicationID: String, val language: String) : CacheKey("sideEffectTaxonomy:$medicationID:$language", 60.0)
    data object MentalHealthHistory : CacheKey("mentalHealthHistory", 60.0)

    /** Not on iOS, which brings the questionnaires along. Their words change with a release of the server. */
    data class QuestionnaireWording(val locale: String) : CacheKey("questionnaireWording:$locale", oneDay)
    data object CustomMetrics : CacheKey("customMetrics", 60.0)

    /** Read when the page opens, never at launch. */
    data object Visits : CacheKey("visits", 60.0)

    /** Under which the row is stored. */
    val persistentHash: String
        get() = persistentHash(AppLanguage.current)

    /**
     * The server words its answers in the interface language, so every row
     * belongs to one, whatever the key. Null is a row that does not say which.
     */
    fun persistentHash(language: AppLanguage?): String = sha256Hex(if (language == null) canonicalString else "$canonicalString|${language.rawValue}")

    /** Where else a row of this key can lie. */
    val hashesInOtherLanguages: List<String>
        get() = (listOf(null) + AppLanguage.entries.filter { it != AppLanguage.current }).map(::persistentHash)

    /**
     * A metric without readings is not asked for every 30 seconds, an unusable briefing not only tomorrow. Scores that
     * still wait for the night are old at once; the stored ones show while the next answer is on its way.
     */
    val staleAfterWhenEmpty: Double
        get() = when (this) {
            is MeasurementSeries, is DailyBriefing -> 5.0 * 60
            // Scores that still rest on yesterday are drawn, and asked for again at once.
            is DerivedMetric, is DerivedBatch -> 0.0
            else -> staleAfter
        }

    companion object {
        /** 26 weeks, the longest window the settings offer. Shorter ones are cut from it. */
        const val complianceWindowDays = 182
        private const val oneDay = 24.0 * 60 * 60
    }
}

// omitted: insightsRecovery: gone since iOS 1.7.3, the recovery is built from the summaries of all types
