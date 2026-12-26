package dev.healthlog.android.stores

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.healthlog.android.models.MetricKind
import dev.healthlog.android.models.MetricTypeKindResolver
import dev.healthlog.android.models.PersonalRecord
import dev.healthlog.android.models.PersonalRecordDTO
import dev.healthlog.android.models.TimeBucket
import dev.healthlog.android.repositories.PersonalRecordsRepository
import dev.healthlog.android.util.Calendar
import dev.healthlog.android.util.HLClock
import dev.healthlog.android.util.HLError
import dev.healthlog.android.util.HLWeekStart
import dev.healthlog.android.util.timeIntervalSince
import dev.healthlog.android.util.trimmingWhitespaces
import java.time.Instant
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope

/** The personal records: what the server keeps, and beside it what the phone works out from the daily steps. */
class PersonalRecordsStore(
    private val repo: PersonalRecordsRepository,
    private val derivedSource: PersonalRecordsDerivedSource? = null,
    private val sparklineProvider: PersonalRecordsSparklineProvider? = null,
    private val clock: () -> Instant = { HLClock.now() },
) : LogoutClearable {
    var records: List<PersonalRecordDTO> by mutableStateOf(emptyList())
        private set
    var isLoading by mutableStateOf(false)
        private set
    var error: HLError? by mutableStateOf(null)
        private set
    var currentMetricType: String? by mutableStateOf(null)
        private set
    var enrichedRecords: List<PersonalRecord> by mutableStateOf(emptyList())
        private set
    var selectedBucket: TimeBucket by mutableStateOf(TimeBucket.week)
    private val revalidationGate = RevalidationGate(ttl = 60.0)

    suspend fun load(metricType: String? = null, limit: Int = 100) {
        currentMetricType = metricType
        isLoading = true
        error = null
        try {
            val serverRecords = repo.list(metricType = metricType, limit = limit)
            records = merge(serverRecords, derived = derivedRecords(metricType, serverRecords))
            enrich()
            revalidationGate.markLoaded()
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (failure: Exception) {
            error = failure.asHLError()
            // What the phone works out itself still stands.
            val derived = derivedRecords(metricType, emptyList())
            if (derived.isEmpty()) return
            records = derived
            error = null
            enrich()
        } finally {
            isLoading = false
        }
    }

    suspend fun refresh() = load(metricType = currentMetricType)

    suspend fun revalidateIfStale() {
        if (records.isEmpty() || revalidationGate.isStale()) refresh()
    }

    val hasRecords: Boolean
        get() = records.isNotEmpty()

    override fun clearOnLogout() {
        records = emptyList()
        enrichedRecords = emptyList()
        isLoading = false
        error = null
        currentMetricType = null
        selectedBucket = TimeBucket.week
        revalidationGate.forget()
    }

    /** The first of several equal ones, as `max(by:)` finds it: older records of one window all weigh the same. */
    val heroRecord: PersonalRecord?
        get() = enrichedRecords.maxByOrNull { it.impressiveness }

    val visibleRecords: List<PersonalRecord>
        get() = enrichedRecords.filter { selectedBucket in it.buckets }

    /** Told by the word in their name, which every language keeps. */
    val streakRecords: List<PersonalRecord>
        get() = enrichedRecords.filter(::isStreak)

    suspend fun enrich() {
        val now = clock()
        val rawRecords = records
        val previousByRecord = previousValuesByRecord(rawRecords)
        enrichedRecords = coroutineScope {
            rawRecords.map { async { enrich(it, previousValue = previousByRecord[it.id], provider = sparklineProvider, now = now) } }.awaitAll()
        }
    }

    /** Where the server has a record, the phone works out none. */
    private suspend fun derivedRecords(filteredBy: String?, serverRecords: List<PersonalRecordDTO>): List<PersonalRecordDTO> =
        derivedSource?.derivedRecords(metricTypeFilter = filteredBy, excluding = serverRecords.map { it.metricType }.toSet()).orEmpty()

    companion object {
        fun isStreak(record: PersonalRecord): Boolean = streakWords.any { it in record.base.metricSlot.orEmpty().lowercase() }

        private val streakWords = listOf("serie", "streak", "연속", "reeks", "racha", "серия", "连续")

        fun merge(serverRecords: List<PersonalRecordDTO>, derived: List<PersonalRecordDTO>): List<PersonalRecordDTO> = serverRecords + derived

        private data class Series(val metricType: String, val metricSlot: String, val unit: String)

        /** The next older one of the same kind, slot and unit. */
        fun previousValuesByRecord(records: List<PersonalRecordDTO>): Map<String, Double> = records
            .groupBy { Series(it.metricType, it.metricSlot.orEmpty(), it.unit.trimmingWhitespaces().lowercase()) }.values
            .flatMap { series -> series.sortedByDescending { it.achievedAt }.zipWithNext { newer, older -> newer.id to older.value } }
            .toMap()

        suspend fun enrich(
            record: PersonalRecordDTO,
            previousValue: Double?,
            provider: PersonalRecordsSparklineProvider?,
            now: Instant,
            calendar: Calendar = Calendar.current,
            firstWeekday: Int = HLWeekStart.bucketFirstWeekday() ?: TimeBucket.deviceFirstWeekday,
        ): PersonalRecord {
            val kind = MetricTypeKindResolver.kind(forMetricType = record.metricType)
            val buckets = TimeBucket.buckets(achievedAt = record.achievedAt, now = now, calendar = calendar, firstWeekday = firstWeekday)
            val sparkline = kind?.let { provider?.sparkline(`for` = it, endingAt = record.achievedAt) } ?: PersonalRecordsSparklineSnapshot.empty
            return PersonalRecord(
                id = record.id,
                base = record,
                kind = kind,
                sparklineValues = sparkline.values,
                peakIndex = sparkline.peakIndex,
                previousValue = previousValue,
                buckets = buckets,
                impressiveness = impressivenessScore(record, TimeBucket.narrowest(of = buckets), now),
            )
        }

        /** A newer window weighs more, and within one the newer day. */
        fun impressivenessScore(record: PersonalRecordDTO, bucket: TimeBucket, now: Instant): Double {
            val bucketWeight = when (bucket) {
                TimeBucket.week -> 0.85
                TimeBucket.month -> 0.70
                TimeBucket.year -> 0.55
                TimeBucket.allTime -> 0.40
            }
            val secondsSince = now.timeIntervalSince(record.achievedAt)
            val recencyNudge = maxOf(0.0, 0.15 - minOf(secondsSince / 86400 / 365, 0.15))
            return minOf(1.0, bucketWeight + recencyNudge)
        }
    }
}

interface PersonalRecordsDerivedSource {
    suspend fun derivedRecords(metricTypeFilter: String?, excluding: Set<String>): List<PersonalRecordDTO>
}

/** The way to a record, the oldest first. */
data class PersonalRecordsSparklineSnapshot(val values: List<Double>, val peakIndex: Int?) {
    companion object {
        val empty = PersonalRecordsSparklineSnapshot(values = emptyList(), peakIndex = null)
    }
}

interface PersonalRecordsSparklineProvider {
    suspend fun sparkline(`for`: MetricKind, endingAt: Instant): PersonalRecordsSparklineSnapshot
}

// omitted: previousValuesByType: iOS 1.7.3 has previousValuesByRecord in its place
