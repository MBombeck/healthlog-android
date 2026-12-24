package dev.healthlog.android.stores

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.healthlog.android.models.ActivityCalendarSummary
import dev.healthlog.android.models.ServerFeatureKey
import dev.healthlog.android.models.ServerFeatureKeys
import dev.healthlog.android.models.WorkoutHrSeriesDTO
import dev.healthlog.android.models.WorkoutListEntryDTO
import dev.healthlog.android.models.WorkoutListResponseDTO
import dev.healthlog.android.models.WorkoutSamplesDTO
import dev.healthlog.android.models.WorkoutSportCount
import dev.healthlog.android.models.WorkoutsListLayoutPut
import dev.healthlog.android.models.WorkoutsSummaryLayout
import dev.healthlog.android.repositories.WorkoutsRepository
import dev.healthlog.android.services.HealthKitWorkoutDetailServicing
import dev.healthlog.android.services.WorkoutHRSample
import dev.healthlog.android.util.HLClock
import dev.healthlog.android.util.HLError
import dev.healthlog.android.util.LTTB
import dev.healthlog.android.util.localized
import dev.healthlog.android.util.resultOf
import dev.healthlog.android.util.timeIntervalSinceReferenceDate
import java.time.Instant
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope

/**
 * The list of workouts, page by page, and the one that is open. Every page goes
 * into the rows that are held, so a list somebody scrolled through is never cut
 * back to its first page.
 */
class WorkoutsStore(
    private val repo: WorkoutsRepository,
    private val hkDetail: HealthKitWorkoutDetailServicing? = null,
    private val now: () -> Instant = { HLClock.now() },
    private val featureKeys: () -> String? = { ServerFeatureKeys.storedValue() },
) : LogoutClearable {
    var workouts: List<WorkoutListEntryDTO> by mutableStateOf(emptyList())
        private set

    /** Of the last page. The total counts the whole list. */
    var meta: WorkoutListResponseDTO.Meta? by mutableStateOf(null)
        private set
    var isLoading by mutableStateOf(false)
        private set
    var error: HLError? by mutableStateOf(null)
        private set
    var isLoadingMore by mutableStateOf(false)
        private set

    /** Holds further pages back until [retryNextPage]. */
    var loadMoreError: HLError? by mutableStateOf(null)
        private set
    var currentLimit by mutableIntStateOf(50)
        private set

    /** Where the next page begins. */
    var currentOffset by mutableIntStateOf(0)
        private set
    var currentSportType: String? by mutableStateOf(null)
        private set

    // MARK: - Vocabulary and summary

    /** Every sport of the account, the most frequent first. Null until the server said so. */
    var sports: List<WorkoutSportCount>? by mutableStateOf(null)
        private set
    var sources: List<String>? by mutableStateOf(null)
        private set
    var summaryLayout: WorkoutsSummaryLayout? by mutableStateOf(null)
        private set
    var monthSummary: ActivityCalendarSummary? by mutableStateOf(null)
        private set

    /** The server had no rows left although the total promised some. */
    private var pagingExhausted by mutableStateOf(false)

    /** What a page answers belongs to the list that asked for it. */
    private var generation = 0

    /** The total changed from one page to the next: rows moved meanwhile. */
    private var totalDrifted by mutableStateOf(false)

    /** The end was checked against the first page once. */
    private var settled by mutableStateOf(false)
    private var isRevalidating = false

    // MARK: - Detail surface

    /** Outlives a new list, so the page of a workout opens with it. */
    var detail: WorkoutListEntryDTO? by mutableStateOf(null)
        private set

    /** Read it with [hrCurve]: the curve of one workout must never stand on the page of another. */
    var detailHRCurve: WorkoutHRCurve? by mutableStateOf(null)
        private set
    val detailHRSeries: List<WorkoutHRSample>?
        get() = detailHRCurve?.samples
    private var detailGeneration = 0
    var detailLoading by mutableStateOf(false)
        private set
    var detailError: HLError? by mutableStateOf(null)
        private set
    var deleteError: String? by mutableStateOf(null)
        private set
    private val revalidationGate = RevalidationGate(ttl = 60.0)
    private var summaryGeneration = 0

    suspend fun load(limit: Int? = null) {
        if (limit != null) currentLimit = limit
        generation += 1
        val token = generation
        isLoading = true
        isLoadingMore = false
        isRevalidating = false
        error = null
        try {
            val response = fetchPage(offset = 0)
            if (token != generation) return
            workouts = response.workouts.distinctBy { it.id }
            meta = response.meta
            takeVocabulary(response)
            currentOffset = response.workouts.size
            pagingExhausted = false
            totalDrifted = false
            settled = false
            loadMoreError = null
            revalidationGate.markLoaded(now = now())
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (error: Exception) {
            if (token == generation) this.error = mapped(error)
        } finally {
            if (token == generation) isLoading = false
        }
    }

    suspend fun refresh() = load(limit = currentLimit)

    /** The rows of the old filter go at once, so the two lists never mix. */
    suspend fun setSportType(sportType: String?) {
        if (sportType == currentSportType) return
        currentSportType = sportType
        workouts = emptyList()
        meta = null
        currentOffset = 0
        load()
    }

    val hasMorePages: Boolean
        get() {
            val meta = meta
            if (meta == null || pagingExhausted) return false
            return currentOffset < meta.total || needsSettle(meta.total)
        }

    /** Every row that comes into view may call it. It does nothing while a page is on its way or one has failed. */
    suspend fun loadNextPage() {
        val meta = meta
        if (!hasMorePages || meta == null || isLoading || isLoadingMore || isRevalidating || loadMoreError != null) return
        val token = generation
        isLoadingMore = true
        try {
            if (currentOffset >= meta.total) {
                settled = true
                mergeFirstPage(token = token, bypassFreshCache = true)
            } else {
                fetchFollowingPages(token = token)
            }
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (error: Exception) {
            if (token == generation && !isCancellation(error)) loadMoreError = mapped(error)
        } finally {
            if (token == generation) isLoadingMore = false
        }
    }

    suspend fun retryNextPage() {
        loadMoreError = null
        loadNextPage()
    }

    /** At the end, and yet the rows and the total disagree: one may have been skipped or deleted behind us. */
    private fun needsSettle(total: Int): Boolean = !settled && (workouts.size != total || totalDrifted)

    /** The next page. Rows that are held beyond it are read again in the same go. */
    private suspend fun fetchFollowingPages(token: Int) {
        var rounds = 0
        do {
            val offset = currentOffset
            val response = fetchPage(offset = offset)
            if (token != generation) return
            meta?.total?.let { if (it != response.meta.total) totalDrifted = true }
            workouts = WorkoutPageMerge.merge(workouts, page = response.workouts, offset = offset, limit = currentLimit)
            meta = response.meta
            currentOffset = offset + response.workouts.size
            if (response.workouts.isEmpty()) pagingExhausted = true
            revalidationGate.markLoaded(now = now())
            rounds += 1
        } while (currentOffset < workouts.size && hasMorePages && rounds < maxPagesPerCall)
    }

    private suspend fun mergeFirstPage(token: Int, bypassFreshCache: Boolean) {
        val heldBefore = workouts.size
        val offsetBefore = currentOffset
        val totalBefore = meta?.total ?: 0
        val response = fetchPage(offset = 0, bypassFreshCache = bypassFreshCache)
        if (token != generation) return
        workouts = WorkoutPageMerge.merge(workouts, page = response.workouts, offset = 0, limit = currentLimit)
        meta = response.meta
        takeVocabulary(response)
        currentOffset = WorkoutPageMerge.offsetAfterFirstPage(
            heldBefore = heldBefore,
            offsetBefore = offsetBefore,
            totalBefore = totalBefore,
            heldAfter = workouts.size,
            pageCount = response.workouts.size,
            newTotal = response.meta.total,
        )
        pagingExhausted = false
        totalDrifted = false
        revalidationGate.markLoaded(now = now())
    }

    private suspend fun fetchPage(offset: Int, bypassFreshCache: Boolean = false): WorkoutListResponseDTO =
        repo.list(limit = currentLimit, offset = offset, sportType = currentSportType, bypassFreshCache = bypassFreshCache)

    /** For tests. */
    internal fun seedServer150(sports: List<WorkoutSportCount>, sources: List<String>, layout: WorkoutsSummaryLayout, month: ActivityCalendarSummary) {
        this.sports = sports
        this.sources = sources
        summaryLayout = layout
        monthSummary = month
    }

    /** Comes with a first page only. A page without it leaves what is held. */
    private fun takeVocabulary(response: WorkoutListResponseDTO) {
        response.sports?.let { sports = it }
        response.sources?.let { sources = it }
    }

    /** Coming back to the list. After a minute the first page is read again and put into the rows. */
    suspend fun revalidateIfStale() {
        if (workouts.isEmpty()) return load()
        if (!revalidationGate.isStale(now = now()) || isLoading || isLoadingMore || isRevalidating) return
        val token = generation
        isRevalidating = true
        settled = false
        try {
            mergeFirstPage(token = token, bypassFreshCache = false)
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (error: Exception) {
            if (token == generation && !isCancellation(error)) this.error = mapped(error)
        } finally {
            if (token == generation) isRevalidating = false
        }
    }

    suspend fun loadDetail(id: String) {
        detailGeneration += 1
        val token = detailGeneration
        // Before the first wait: a slow or a failing read must not leave it on this page.
        if (detailHRCurve?.workoutID != id) detailHRCurve = null
        detailLoading = true
        detailError = null
        try {
            val dto = repo.workout(id = id)
            if (token != detailGeneration) return
            detail = dto
            val series = resolveDetailHRSeries(dto)
            if (token != detailGeneration) return
            detailHRCurve = series?.let { WorkoutHRCurve(workoutID = id, samples = it) }
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (error: Exception) {
            if (token == detailGeneration && !isCancellation(error)) detailError = mapped(error)
        } finally {
            if (token == detailGeneration) detailLoading = false
        }
    }

    fun hrCurve(`for`: String): WorkoutHRCurve? = detailHRCurve?.takeIf { it.workoutID == `for` }

    /** What was recorded, else what this phone has, else what the server put together. */
    private suspend fun resolveDetailHRSeries(dto: WorkoutListEntryDTO): List<WorkoutHRSample>? {
        hrSeries(from = dto.samples)?.let { return it }
        val start = dto.startedAt
        val end = dto.endedAt
        if (start != null && end != null && hkDetail != null) {
            hkDetail.heartRateSeries(from = start, to = end).takeIf { it.isNotEmpty() }?.let { return it }
        }
        return hrSeries(from = dto.hrSeries, startedAt = start)
    }

    // MARK: - Delete

    /** After the question on the page. When it fails, nothing goes. */
    suspend fun delete(id: String): Boolean {
        deleteError = null
        try {
            repo.deleteWorkout(id = id)
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (error: Exception) {
            if (isCancellation(error)) return false
            deleteError = if (WorkoutsRepository.isSyncedSourceRefusal(error)) localized("workouts.delete.unsupported") else HLError.userFacingText(error)
            return false
        }
        workouts = workouts.filter { it.id != id }
        if (detail?.id == id) detail = null
        if (detailHRCurve?.workoutID == id) detailHRCurve = null
        return true
    }

    // MARK: - Sport filter and summary

    fun isOpen(key: ServerFeatureKey): Boolean = ServerFeatureKeys.isOpen(key, stored = featureKeys())

    /** From the server and never from the rows that happen to be loaded. Empty when there is nothing to choose. */
    val sportFilterOptions: List<WorkoutSportCount>
        get() {
            val sports = sports
            if (!isOpen(ServerFeatureKey.workoutsListVocabulary) || sports == null) return emptyList()
            // A filter in force must stay removable.
            return if (sports.size > 1 || currentSportType != null) sports else emptyList()
        }

    val listSources: List<String>
        get() = if (isOpen(ServerFeatureKey.workoutsListVocabulary)) sources.orEmpty() else emptyList()

    val summaryContractOpen: Boolean
        get() = isOpen(ServerFeatureKey.workoutsSummaryLayout) && isOpen(ServerFeatureKey.activityCalendarChange)

    data class ShownSummary(val measure: WorkoutsSummaryLayout.Measure, val figure: ActivityCalendarSummary.Comparison?)

    /** What stands on top of the page. */
    val shownSummary: ShownSummary?
        get() {
            val month = monthSummary
            if (!summaryContractOpen || month == null) return null
            val layout = summaryLayout ?: WorkoutsSummaryLayout.default
            if (!layout.summary) return null
            val measure = layout.shownMeasure(available = month.available) ?: return null
            return ShownSummary(measure, month.summary.comparison(measure))
        }

    suspend fun loadSummary() {
        summaryGeneration += 1
        val token = summaryGeneration
        if (!summaryContractOpen) {
            summaryLayout = null
            monthSummary = null
            return
        }
        val (readLayout, readMonth) = coroutineScope {
            val layout = async { resultOf { repo.workoutsSummaryLayout() }.getOrNull() }
            val month = async { resultOf { repo.activityMonthSummary() }.getOrNull() }
            layout.await() to month.await()
        }
        if (token != summaryGeneration) return
        readLayout?.let { summaryLayout = it }
        readMonth?.let { monthSummary = it }
    }

    suspend fun setSummaryShown(shown: Boolean) {
        val current = summaryLayout ?: WorkoutsSummaryLayout.default
        if (current.summary == shown) return
        save(current.copy(summary = shown), body = WorkoutsListLayoutPut.of(summary = shown))
    }

    suspend fun setSummaryMeasure(measure: WorkoutsSummaryLayout.Measure) {
        val current = summaryLayout ?: WorkoutsSummaryLayout.default
        if (measure == WorkoutsSummaryLayout.Measure.unknown || current.measure == measure) return
        save(current.copy(measure = measure), body = WorkoutsListLayoutPut.of(summaryMeasure = measure))
    }

    /** The page follows at once, the answer settles it, and a failure puts the old choice back. */
    private suspend fun save(next: WorkoutsSummaryLayout, body: WorkoutsListLayoutPut) {
        if (!isOpen(ServerFeatureKey.workoutsSummaryLayout)) return
        val previous = summaryLayout
        summaryLayout = next
        val token = summaryGeneration
        try {
            val saved = repo.saveWorkoutsSummaryLayout(body)
            if (token == summaryGeneration && saved != null) summaryLayout = saved
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (_: Exception) {
            if (token == summaryGeneration) summaryLayout = previous
        }
    }

    // MARK: - Logout

    override fun clearOnLogout() {
        repo.invalidateCache()
        deleteError = null
        workouts = emptyList()
        meta = null
        error = null
        loadMoreError = null
        isLoading = false
        isLoadingMore = false
        pagingExhausted = false
        totalDrifted = false
        settled = false
        isRevalidating = false
        generation += 1
        currentLimit = 50
        currentOffset = 0
        currentSportType = null
        revalidationGate.forget()
        sports = null
        sources = null
        summaryLayout = null
        monthSummary = null
        summaryGeneration += 1
        detail = null
        detailHRCurve = null
        detailLoading = false
        detailError = null
        detailGeneration += 1
    }

    companion object {
        private const val maxPagesPerCall = 50

        private fun mapped(error: Exception): HLError = error as? HLError ?: HLError.Unknown(error.toString())

        /** A page that was given up with its row is no failure. */
        private fun isCancellation(error: Exception): Boolean = error is HLError.Canceled

        /** Null when no sample has a heart rate. */
        fun hrSeries(from: WorkoutSamplesDTO?): List<WorkoutHRSample>? =
            from?.samples?.mapNotNull { sample -> sample.hr?.takeIf { it > 0 }?.let { WorkoutHRSample(timestamp = sample.t, bpm = it) } }?.ifEmpty { null }

        /** Counted from the start of the workout. Without it the curve has no place in time. */
        fun hrSeries(from: WorkoutHrSeriesDTO?, startedAt: Instant?): List<WorkoutHRSample>? {
            if (from == null || startedAt == null) return null
            return from.points.filter { it.mean > 0 }.map { WorkoutHRSample(timestamp = startedAt.plusSeconds(it.tSec.toLong()), bpm = it.mean) }.ifEmpty { null }
        }
    }
}

/** The curve of one workout: all of it for what is said and compared, a thinned copy for the chart. */
class WorkoutHRCurve(val workoutID: String, val samples: List<WorkoutHRSample>, plotThreshold: Int = LTTB.seriesPlotThreshold) {
    val plotted: List<WorkoutHRSample> =
        LTTB.downsample(samples, threshold = plotThreshold, x = { it.timestamp.timeIntervalSinceReferenceDate }, y = { it.bpm })
    val minimumBPM: Double = samples.minOfOrNull { it.bpm } ?: 0.0
    val maximumBPM: Double = samples.maxOfOrNull { it.bpm } ?: 0.0
}

// omitted: featureKeysValue, uniqued: one expression each, where they are used
// inlined: seedServer150ForTesting: `seedServer150`
