package dev.healthlog.android.stores

import dev.healthlog.android.cache.CacheKey
import dev.healthlog.android.cache.Cached
import dev.healthlog.android.cache.SWRCoordinator
import dev.healthlog.android.cache.writtenAt
import dev.healthlog.android.models.ComplianceSnapshot
import dev.healthlog.android.models.DashboardSummary
import dev.healthlog.android.models.Greeting
import dev.healthlog.android.repositories.MeasurementsRepository
import dev.healthlog.android.services.AuthenticatedSessionLease
import dev.healthlog.android.util.HLClock
import dev.healthlog.android.util.timeIntervalSince
import java.time.Instant
import java.time.LocalDate

// The last known values of the start page, for a start without a connection.
// Whatever stands there from an old row says since when it stands.

/** A stored summary, with the moment it was stored. */
internal fun DashboardStore.showStored(value: DashboardSummary, storedAt: Instant) {
    assignSummaryIfChanged(value)
    lastUpdatedAt = storedAt
    summaryStoredAt = storedAt.takeIf(::isOld)
    showsEarlierDay = false
}

/**
 * The key of a summary has its day, so the first start of a day finds none. The
 * last one of an earlier day still has the tiles. Its greeting, its doses and its
 * hint were about that day and stay behind. False when there is none.
 */
internal suspend fun DashboardStore.showEarlierDay(swr: SWRCoordinator, sessionLease: AuthenticatedSessionLease): Boolean {
    val stored = earlierSummary(swr) ?: return false
    if (!authenticatedEffectIsCurrent(sessionLease)) return false
    val tiles = stored.value.copy(greeting = Greeting("", HLClock.now()), compliance = ComplianceSnapshot(0, 0), highlightInsight = null)
    showStored(tiles, storedAt = stored.updatedAt)
    showsEarlierDay = true
    isShowingStaleCache = true
    return true
}

private suspend fun DashboardStore.earlierSummary(swr: SWRCoordinator): Cached<DashboardSummary>? {
    val today = LocalDate.parse(dashboardSummaryKey.day)
    return (1L..storedDays).firstNotNullOfOrNull { swr.peek<DashboardSummary>(CacheKey.DashboardSummary(today.minusDays(it).toString())) }
}

/** No row gets older on the shelf. */
private const val storedDays = 30L

/** After a read for the tiles: how old the page of readings behind them is. */
suspend fun DashboardStore.noteReadingsAge(measurementsRepo: MeasurementsRepository) {
    val sessionLease = captureAuthenticatedSessionLease() ?: return
    val written = measurementsRepo.swr?.writtenAt(CacheKey.MeasurementsRecent(limit = 400))
    if (authenticatedEffectIsCurrent(sessionLease)) readingsStoredAt = written?.takeIf(::isOld)
}

private fun isOld(storedAt: Instant): Boolean = HLClock.now().timeIntervalSince(storedAt) > ChartDetailStore.currentFor

/** "As of 14:32" over the values of the start page, the oldest of them. Null while they are current. */
fun DashboardStore.storedAgeCaption(now: Instant = HLClock.now()): String? = ageCaption(listOfNotNull(summaryStoredAt, readingsStoredAt).minOrNull(), now = now)
