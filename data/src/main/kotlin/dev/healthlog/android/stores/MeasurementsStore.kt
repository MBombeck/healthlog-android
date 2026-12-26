package dev.healthlog.android.stores

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.healthlog.android.cache.CacheKey
import dev.healthlog.android.cache.SWRCoordinator
import dev.healthlog.android.cache.SWRState
import dev.healthlog.android.models.GlucoseContext
import dev.healthlog.android.models.GlucoseContextEdit
import dev.healthlog.android.models.Measurement
import dev.healthlog.android.models.MeasurementPatch
import dev.healthlog.android.models.MeasurementValue
import dev.healthlog.android.models.MetricKind
import dev.healthlog.android.models.PersonalRecord
import dev.healthlog.android.models.PersonalRecordDTO
import dev.healthlog.android.models.TimeBucket
import dev.healthlog.android.repositories.MeasurementsRepository
import dev.healthlog.android.repositories.completed
import dev.healthlog.android.repositories.fetchRecentDirect
import dev.healthlog.android.repositories.recent
import dev.healthlog.android.repositories.update
import dev.healthlog.android.services.AuthenticatedSessionLease
import dev.healthlog.android.services.AuthenticatedSessionLeaseRegistry
import dev.healthlog.android.util.HLClock
import dev.healthlog.android.util.HLError
import dev.healthlog.android.util.StoreEffectDiagnostics
import dev.healthlog.android.util.Task
import dev.healthlog.android.util.UserDefaults
import dev.healthlog.android.util.trimmingWhitespacesAndNewlines
import java.time.Instant
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.takeWhile

/**
 * What the store writes into the health store of the phone. The sync module
 * answers; without it nothing is written. Copies are told apart by the id of the
 * server, so nothing is written twice, and only what HealthLog wrote itself is
 * ever changed or taken away.
 */
interface MeasurementMirror {
    /** One that was entered here. */
    suspend fun write(measurement: Measurement)

    /** Those of the web and of other phones. */
    suspend fun mirrorServerMeasurements(page: List<Measurement>)
    suspend fun replaceOwnCopy(of: Measurement, with: Measurement)
    suspend fun removeOwnCopies(of: Measurement)
}

/**
 * The newest readings of every kind, and entering, changing and deleting one.
 * Each change shows at once and is taken back when the server refuses it. An
 * answer that was asked for before a change is thrown away: it would bring a
 * deleted reading back.
 */
class MeasurementsStore(
    internal val repo: MeasurementsRepository,
    internal val healthKit: MeasurementMirror? = null,
    val undoCoordinator: UndoCoordinator? = null,
    /** Without it every load asks the server. */
    private val swr: SWRCoordinator? = null,
    /** Where the version of the server is remembered. */
    internal val serverVersionDefaults: UserDefaults = UserDefaults.standard,
) : LogoutClearable {
    private var held: List<Measurement> by mutableStateOf(emptyList())

    /** The newest first. */
    var recent: List<Measurement>
        get() = held
        internal set(value) {
            held = value
            onRecentDidChange?.invoke(value)
        }

    /** For the widget. */
    var onRecentDidChange: ((List<Measurement>) -> Unit)? = null

    /** A reading that was saved just now. `AppContainer` celebrates it when it beats a record. */
    var onCaptured: ((Measurement) -> Unit)? = null

    /** Steps by day. In [recent] they push each other out. */
    var seriesBackedByKind: Map<MetricKind, List<Measurement>> by mutableStateOf(emptyMap())
        internal set
    var isLoading by mutableStateOf(false)
        private set
    var error: HLError? by mutableStateOf(null)
        internal set

    /** The kinds with any reading at all. Grows only: a failed answer takes none away. */
    var availableKinds: Set<MetricKind> by mutableStateOf(emptySet())
        internal set
    var onAvailabilityDidChange: ((Set<MetricKind>) -> Unit)? = null
    var isShowingStaleCache by mutableStateOf(false)
        internal set
    var lastUpdatedAt: Instant? by mutableStateOf(null)
        internal set

    /** Counts the changes. A load that began before one of them publishes nothing. */
    internal var mutationGeneration = 0L

    /** Counts the writes the server has taken. A page with a list of its own loads again. */
    var settledWrites: Long by mutableStateOf(0L)
        internal set
    internal var seriesHydrationTask: Job? = null

    /** Whether anything shows the series of a day total now. Nothing does here: on iOS it is a widget with the steps. */
    internal var showsSeriesBacked: suspend () -> Boolean = { false }
    private var latestPageMirrorTask: Job? = null
    private var authenticatedSessionRegistry = AuthenticatedSessionLeaseRegistry().apply { activate(ownerID = "_anonymous") }
    private var authenticatedSessionOwnerProvider: () -> String? = { "_anonymous" }
    private var ownsAuthenticatedSessionRegistry = true

    fun bindAuthenticatedSessionRegistry(registry: AuthenticatedSessionLeaseRegistry, ownerIDProvider: () -> String?) {
        check(ownsAuthenticatedSessionRegistry) { "authenticated registry already bound" }
        authenticatedSessionRegistry.invalidate()
        authenticatedSessionRegistry = registry
        authenticatedSessionOwnerProvider = ownerIDProvider
        ownsAuthenticatedSessionRegistry = false
    }

    internal fun captureAuthenticatedSessionLease(): AuthenticatedSessionLease? {
        val ownerID = authenticatedSessionOwnerProvider()?.trimmingWhitespacesAndNewlines()?.ifEmpty { null } ?: return null
        return authenticatedSessionRegistry.capture(ownerID = ownerID)
    }

    private fun refuse(refusal: StoreEffectDiagnostics.Refusal) =
        StoreEffectDiagnostics.recordRefusal(refusal, StoreEffectDiagnostics.Store.measurements)

    /** [force] asks the server although the stored answer is fresh. */
    suspend fun load(limit: Int = 400, force: Boolean = false) {
        val lease = captureAuthenticatedSessionLease() ?: return refuse(StoreEffectDiagnostics.Refusal.leaseUnavailable)
        try {
            if (!lease.isCurrent()) return
            refreshSeriesBackedKinds(lease)
            if (swr == null) loadDirect(limit, lease) else loadCached(swr, limit, force, lease)
        } finally {
            // Also when the page went away meanwhile, or it would load for ever. The next account's flag is not ours.
            if (lease.ownsRegistryGeneration) {
                if (isLoading) refuse(StoreEffectDiagnostics.Refusal.loadInterrupted)
                isLoading = false
            }
        }
    }

    private suspend fun loadCached(swr: SWRCoordinator, limit: Int, force: Boolean, lease: AuthenticatedSessionLease) {
        val loadGeneration = mutationGeneration
        val stream = swr.observe<List<Measurement>>(CacheKey.MeasurementsRecent(limit), forceRevalidate = force) { repo.fetchRecentDirect(limit) }
        stream.takeWhile {
            lease.isCurrent().also { current -> if (!current) refuse(StoreEffectDiagnostics.Refusal.leaseRetired) }
        }.collect { state ->
            when (state) {
                is SWRState.Empty -> {
                    isLoading = true
                    error = null
                }
                is SWRState.Cached -> {
                    applyCachedRecent(state.value, loadGeneration)
                    isLoading = false
                }
                is SWRState.Fresh -> {
                    val applied = applyFreshRecent(state.value, loadGeneration)
                    isLoading = false
                    error = null
                    // Not for a page that was thrown away: it would write the deleted reading again.
                    if (applied) mirror(state.value, lease)
                }
                is SWRState.Failed -> {
                    val lastKnown = state.lastKnown
                    // [lastUpdatedAt] stays: nothing newer came.
                    if (lastKnown != null && mutationGeneration == loadGeneration) {
                        recent = lastKnown
                        isShowingStaleCache = true
                    }
                    if (!state.error.isUnanswered && mutationGeneration == loadGeneration) {
                        recent = emptyList()
                        isShowingStaleCache = false
                    }
                    isLoading = false
                    error = state.error
                }
            }
        }
    }

    private suspend fun mirror(page: List<Measurement>, lease: AuthenticatedSessionLease) {
        val healthKit = healthKit ?: return
        latestPageMirrorTask?.cancelAndJoin()
        if (!lease.isCurrent()) return
        latestPageMirrorTask = Task { if (lease.isCurrent()) healthKit.mirrorServerMeasurements(page) }
    }

    private suspend fun loadDirect(limit: Int, lease: AuthenticatedSessionLease) {
        isLoading = true
        error = null
        try {
            val value = repo.recent(limit = limit)
            if (!lease.isCurrent()) return
            recent = value
            lastUpdatedAt = HLClock.now()
            isShowingStaleCache = false
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (failure: Exception) {
            if (lease.isCurrent()) error = failure.asHLError()
        }
        if (lease.isCurrent()) isLoading = false
    }

    /**
     * Shows the edit at once and the answer of the server after it. False also
     * for one that waits in the outbox; then it stays on the page.
     */
    suspend fun update(
        measurement: Measurement,
        value: MeasurementValue,
        recordedAt: Instant,
        note: String?,
        glucoseContext: GlucoseContext? = null,
    ): Boolean {
        val lease = captureAuthenticatedSessionLease() ?: return false
        val snapshot = recent
        val context = if (measurement.kind == MetricKind.glucose) glucoseContext ?: measurement.glucoseContext else null
        // A changed copy: a reading made anew would lose its zone, its origin and whatever the server adds next.
        val optimistic = measurement.copy(recordedAt = recordedAt, value = value, note = note, glucoseContext = context)
        bumpMutationGeneration()
        recent = snapshot.map { if (it.id == measurement.id) optimistic else it }
        val patch = MeasurementPatch.edit(
            measurement, to = value, at = recordedAt, notes = note, context = context,
            serverTakesContext = GlucoseContextEdit.isSupported(defaults = serverVersionDefaults),
        )
        try {
            lease.requireCurrent()
            val saved = repo.update(measurement.id, patch = patch, kind = measurement.kind, diastolicId = measurement.bloodPressureDiastolicId)
            lease.requireCurrent()
            replaceOwnHealthKitCopy(of = measurement, with = saved)
            noteWriteSettled()
            val merged = saved.completed(after = measurement, glucoseContext = context)
            recent = recent.map { if (it.id == measurement.id) merged else it }
            return true
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (failure: Exception) {
            if (!lease.isCurrent()) return false
            val mapped = failure.asHLError()
            error = mapped
            if (!mapped.shouldPersistToOutbox) recent = snapshot
            return false
        }
    }

    override fun clearOnLogout() {
        seriesHydrationTask?.cancel()
        seriesHydrationTask = null
        latestPageMirrorTask?.cancel()
        latestPageMirrorTask = null
        if (ownsAuthenticatedSessionRegistry) {
            authenticatedSessionRegistry.invalidate()
            authenticatedSessionRegistry.activate(ownerID = "_anonymous")
        }
        bumpMutationGeneration()
        settledWrites = 0
        recent = emptyList()
        seriesBackedByKind = emptyMap()
        availableKinds = emptySet()
        isLoading = false
        error = null
        isShowingStaleCache = false
        lastUpdatedAt = null
    }

    // MARK: - Personal-record detection

    companion object {
        /**
         * The record to celebrate for a reading that was just saved, null when it
         * beats none. The direction of the kept records says what is better. The
         * first reading of a kind is none, nor is one as good as the best, nor
         * blood pressure, whose two values the server compares.
         */
        fun makeCelebrationEvent(`for`: Measurement, snapshot: List<PersonalRecord>, now: Instant): PersonalRecord? {
            val value = (`for`.value as? MeasurementValue.Scalar)?.value ?: return null
            val metricType = personalRecordMetricType(`for`.kind) ?: return null
            val priorRecords = snapshot.filter { it.base.metricType.uppercase() == metricType }
            val direction = priorRecords.map { it.base.direction }.distinct().singleOrNull() ?: return null
            val leader = when (direction) {
                PersonalRecordDTO.Direction.min -> priorRecords.minBy { it.base.value }.takeIf { value < it.base.value }
                PersonalRecordDTO.Direction.max -> priorRecords.maxBy { it.base.value }.takeIf { value > it.base.value }
                PersonalRecordDTO.Direction.unknown -> null
            } ?: return null
            val dto = leader.base.copy(
                id = "celebrate.${`for`.id}", metricType = metricType, metricSlot = null, value = value, achievedAt = `for`.recordedAt,
                sourceMeasurementId = `for`.id, source = "HEALTHLOG_CLIENT", externalId = null, createdAt = now,
            )
            val buckets = TimeBucket.buckets(achievedAt = dto.achievedAt, now = now)
            return PersonalRecord(
                id = dto.id, base = dto, kind = `for`.kind, sparklineValues = leader.sparklineValues, peakIndex = leader.peakIndex,
                previousValue = leader.base.value, buckets = buckets,
                impressiveness = PersonalRecordsStore.impressivenessScore(dto, TimeBucket.narrowest(of = buckets), now),
            )
        }

        /** The word of the server for a kind it keeps records of. */
        fun personalRecordMetricType(`for`: MetricKind): String? = celebrationMetricTypeByKind[`for`]

        private val celebrationMetricTypeByKind = mapOf(
            MetricKind.weight to "WEIGHT",
            MetricKind.bodyFat to "BODY_FAT",
            MetricKind.pulse to "PULSE",
            MetricKind.restingHeartRate to "RESTING_HEART_RATE",
            MetricKind.hrv to "HEART_RATE_VARIABILITY",
            MetricKind.vo2Max to "VO2_MAX",
            MetricKind.spo2 to "OXYGEN_SATURATION",
            MetricKind.bodyTemperature to "BODY_TEMPERATURE",
            MetricKind.steps to "ACTIVITY_STEPS",
            MetricKind.sleep to "SLEEP_DURATION",
            MetricKind.glucose to "BLOOD_GLUCOSE",
        )
    }
}

// inlined: detectAndPublishPersonalRecord, celebrationCoordinator, personalRecordsSnapshot: AppContainer sets `onCaptured`; the records and the celebration are made after this store
// omitted: historicalBackfillTask, historicalBackfillTaskID, runHistoricalHealthKitBackfillIfNeeded, backfillDefaults: the walk through the history comes with the sync module
// omitted: userIDProvider: `bindAuthenticatedSessionRegistry` brings the account along
// inlined: captureLeaseOrRecordRefusal, admitsPublication, settleLoad: stand in `load`
// inlined: authenticatedEffectIsCurrent: `lease.isCurrent()`
// omitted: onSeriesBackedDidChange: feeds the ring of steps on the widget
