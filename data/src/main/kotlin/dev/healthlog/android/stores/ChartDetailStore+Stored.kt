package dev.healthlog.android.stores

import dev.healthlog.android.cache.Cached
import dev.healthlog.android.designsystem.HLTimeFormat
import dev.healthlog.android.models.EmptyReason
import dev.healthlog.android.models.Measurement
import dev.healthlog.android.models.MeasurementSeries
import dev.healthlog.android.models.MetricDataState
import dev.healthlog.android.models.MetricKind
import dev.healthlog.android.models.prefersSeriesForRecent
import dev.healthlog.android.repositories.MeasurementsRepository
import dev.healthlog.android.repositories.measurements
import dev.healthlog.android.repositories.oldestRow
import dev.healthlog.android.repositories.storedRecent
import dev.healthlog.android.repositories.storedSeries
import dev.healthlog.android.util.AppLanguage
import dev.healthlog.android.util.Calendar
import dev.healthlog.android.util.HLClock
import dev.healthlog.android.util.HLError
import dev.healthlog.android.util.LocaleFormats
import dev.healthlog.android.util.UserDefaults
import dev.healthlog.android.util.addingTimeInterval
import dev.healthlog.android.util.localized
import dev.healthlog.android.util.timeIntervalSince
import java.time.Instant
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

// The last known state of the page while its read is on the wire.
//
// A page used to stand empty for the length of a round trip on every start of
// the app, with the curve of an hour ago on the phone. It is drawn now, dimmed
// like any reload and with its age over the values, and replaced as a whole when
// the answer lands. When the answer does not come it stays, with its age, beside
// the error. Whatever the page shows from an old row carries that age, also when
// the cache answered the read itself.

/** Seconds. How old a stored state may be to be drawn: a seventh of the range, one day at the most. Older, the page would open on a window that has moved. */
internal fun ChartDetailStore.Companion.storedStateLimit(rangeDays: Int): Double = minOf(1.0, rangeDays / 7.0) * 86_400

/** Seconds. Up to this age a row counts as current: a read answers from a series of 30 s and a page of 45 s without asking. */
internal val ChartDetailStore.Companion.currentFor: Double
    get() = 60.0

/**
 * Draws the stored series and page of the range when the page shows nothing yet.
 * Both or neither: a series alone would head the page with an average where the
 * latest reading belongs.
 */
internal suspend fun ChartDetailStore.showStoredStateIfEmpty(range: ChartDetailRange, limit: Int, now: Instant = HLClock.now()) {
    if (series != null || recentInRange.isNotEmpty()) return
    val storedSeries = if (ChartDetailStore.kindSupportsSeries(kind)) {
        measurementsRepo.storedSeries(kind = kind, days = range.rawValue)?.takeIf { it.value.points.isNotEmpty() } ?: return
    } else {
        null
    }
    val storedPage: Cached<List<Measurement>> = if (storedSeries != null && kind.prefersSeriesForRecent) {
        Cached(MeasurementsRepository.measurements(fromCumulative = storedSeries.value, kind = kind), storedSeries.updatedAt)
    } else {
        measurementsRepo.storedRecent(kind = kind, limit = limit) ?: return
    }
    val writtenAt = minOf(storedPage.updatedAt, storedSeries?.updatedAt ?: storedPage.updatedAt)
    val age = now.timeIntervalSince(writtenAt)
    val cutoff = now.addingTimeInterval(-range.rawValue * 86_400.0)
    if (age <= ChartDetailStore.currentFor || age > ChartDetailStore.storedStateLimit(rangeDays = range.rawValue)) return
    if (storedPage.value.none { it.recordedAt >= cutoff }) return
    val raw: MeasurementSeries? = storedSeries?.value
    // A newer load that takes over, or a page that goes away, ends this one here.
    val drawn = withContext(Dispatchers.Default) { ChartDetailStore.makeSeries(from = raw, rangeDays = range.rawValue) }
    series = drawn
    applyRecentPage(storedPage.value, currentRange = range, limit = limit)
    storedStateFrom = writtenAt
}

/**
 * Reads off the rows how old the values of a finished read are. The server
 * answered: its rows were written just now, no age. The cache answered in its
 * place: the age of the older row, however old it is.
 *
 * Without [settles] it only ever adds an age. The load calls it before it draws,
 * so an old value is never on the page without one.
 */
internal suspend fun ChartDetailStore.noteAge(of: MetricKind, seriesDays: Int?, pageLimit: Int?, startedAt: Instant, settles: Boolean = true) {
    val written = measurementsRepo.oldestRow(kind = of, seriesDays = seriesDays, pageLimit = pageLimit)
    if (written != null && startedAt.timeIntervalSince(written) > ChartDetailStore.currentFor) {
        storedStateFrom = written
    } else if (settles) {
        if (storedStateFrom != null || storedStateGaveWayAt != null) storedStateGaveWayAt = HLClock.now()
        storedStateFrom = null
    }
}

/**
 * The failed page of a kind without a series, over a stored state: that state is
 * all the page has, so it stays with its age and only the failure is told. True
 * when it did.
 */
internal fun ChartDetailStore.keepsStoredState(after: Exception): Boolean {
    if (storedStateFrom == null || (after as? HLError)?.deniesData == true || ChartDetailStore.kindSupportsSeries(kind)) return false
    recordLoadFailure(after)
    return true
}

/** The server says that this is not for this account (any more), or gone: nothing of it stays on the page. */
internal fun ChartDetailStore.dropDenied(after: Exception) {
    if ((after as? HLError)?.deniesData != true) return
    series = null
    recentInRange = emptyList()
    sourceCountsForRange = emptyList()
    latestRawMeasurement = null
    storedStateFrom = null
    dataState = MetricDataState.Empty(EmptyReason.NoData)
}

// MARK: - The age in words

/** The age of what the chart draws. A chosen part of the day has a read of its own: its points are old only once a newer read of them failed. */
private val ChartDetailStore.chartStateFrom: Instant?
    get() = if (activePartOfDay == null) storedStateFrom else partOfDayChart.readAt.takeIf { partOfDayChart.phase == PartOfDayChart.Phase.failed }

/** "As of 14:32" for the chart alone: on the whole screen, and read aloud. */
fun ChartDetailStore.chartAgeCaption(now: Instant = HLClock.now()): String? = ageCaption(chartStateFrom, now = now)

/** "As of 14:32" over the values of the page, the oldest of them. */
fun ChartDetailStore.pageAgeCaption(now: Instant = HLClock.now()): String? =
    ageCaption(listOfNotNull(storedStateFrom, chartStateFrom).minOrNull(), now = now)

/**
 * The line over the values: their age and, once the answer is there, the moment
 * it came. The line of a page that opened with an old state stays, so what
 * stands under it does not jump up; a page that opened with current values has none.
 */
fun ChartDetailStore.pageAgeLine(now: Instant = HLClock.now()): String? = pageAgeCaption(now = now) ?: ageCaption(storedStateGaveWayAt, now = now)

/** The time, with the day once that was not today. */
internal fun ageCaption(from: Instant?, now: Instant): String? {
    if (from == null) return null
    val text = if (Calendar.current.isDate(from, inSameDayAs = now)) HLTimeFormat.time(from, UserDefaults.standard) else {
        LocaleFormats.current.date(from, "dMMMyjm", AppLanguage.current.formattingLocale, HLClock.zone())
    }
    return localized("med.doseState.asOf %@", text)
}
