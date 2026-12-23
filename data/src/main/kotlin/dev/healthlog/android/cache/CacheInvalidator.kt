package dev.healthlog.android.cache

import dev.healthlog.android.models.MetricKind
import dev.healthlog.android.models.availabilitySummaryKey
import dev.healthlog.android.util.AppLanguage
import dev.healthlog.android.util.HLClock
import dev.healthlog.android.util.ProfileDay
import java.time.Instant
import java.time.ZoneId

/** What a change makes stale. A store says so after its write. */
sealed interface MutationKind {
    data class MeasurementChange(val kind: MetricKind) : MutationKind
    data object MoodEntryChange : MutationKind
    data object MedicationChange : MutationKind
    data object MedicationIntakeChange : MutationKind
    data object InsightsFeedback : MutationKind
    data object SettingsChange : MutationKind

    /** The keys with a day use the day of the account, as the readers do. */
    val affectedKeys: List<CacheKey>
        get() = affectedKeys(profileTimeZone = ProfileDay.timeZone)

    fun affectedKeys(profileTimeZone: ZoneId, now: Instant = HLClock.now()): List<CacheKey> {
        val day = MedicationDayKey.string(now, profileTimeZone)
        val dashboardSummaryKey = CacheKey.DashboardSummary(day)
        return when (this) {
            is MeasurementChange -> listOf(CacheKey.MeasurementsRecent(limit = 50)) + MeasurementSeriesWindows.keys(kind) + listOf(
                CacheKey.MeasurementAvailability,
                CacheKey.MeasurementsRecentKind(type = kind.availabilitySummaryKey ?: kind.rawValue, limit = 400),
                dashboardSummaryKey,
                CacheKey.HealthScore,
                CacheKey.InsightsComprehensive,
                CacheKey.InsightsCards,
            ) + AppLanguage.entries.map { CacheKey.MetricInsights(kind, locale = it.serverCode) }
            is MoodEntryChange -> listOf(
                CacheKey.MoodEntries(days = 7),
                CacheKey.MoodEntries(days = 30),
                CacheKey.MoodEntries(days = 90),
                CacheKey.MoodEntries(days = 365),
                CacheKey.MoodInsights,
                CacheKey.MoodInsightsWindow(days = 30),
                CacheKey.MoodInsightsWindow(days = 90),
                CacheKey.MoodInsightsWindow(days = 180),
                CacheKey.MoodInsightsWindow(days = 365),
                CacheKey.MoodDailySeries,
                dashboardSummaryKey,
                CacheKey.InsightsComprehensive,
                CacheKey.InsightsCards,
                CacheKey.HealthScore,
            )
            is MedicationChange -> listOf(
                CacheKey.MedicationsList,
                CacheKey.MedicationsTodayIntakes(day),
                CacheKey.MedicationsCompliance(days = CacheKey.complianceWindowDays),
                dashboardSummaryKey,
            )
            is MedicationIntakeChange -> listOf(
                CacheKey.MedicationsTodayIntakes(day),
                CacheKey.MedicationsCompliance(days = CacheKey.complianceWindowDays),
                dashboardSummaryKey,
                CacheKey.HealthScore,
            )
            is InsightsFeedback -> listOf(CacheKey.InsightsCards)
            is SettingsChange -> listOf(CacheKey.UserProfile, dashboardSummaryKey)
        }
    }
}

class CacheInvalidator(private val coordinator: SWRCoordinator) {
    suspend fun apply(mutation: MutationKind) = coordinator.invalidate(mutation.affectedKeys)
}
