package dev.healthlog.android.stores

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.referentialEqualityPolicy
import androidx.compose.runtime.setValue
import dev.healthlog.android.cache.CacheKey
import dev.healthlog.android.cache.MedicationDayKey
import dev.healthlog.android.cache.RefreshIntent
import dev.healthlog.android.cache.SWRCoordinator
import dev.healthlog.android.cache.SWRState
import dev.healthlog.android.models.ComplianceCurrentDose
import dev.healthlog.android.models.ComplianceDay
import dev.healthlog.android.models.ComplianceNotApplicableReason
import dev.healthlog.android.models.Medication
import dev.healthlog.android.models.MedicationCompliancePayload
import dev.healthlog.android.models.MedicationComplianceSummaryEntry
import dev.healthlog.android.models.MedicationIntake
import dev.healthlog.android.models.MedicationListLayout
import dev.healthlog.android.repositories.MedicationsRepository
import dev.healthlog.android.repositories.SeenIntake
import dev.healthlog.android.repositories.compliance
import dev.healthlog.android.repositories.complianceSummary
import dev.healthlog.android.repositories.todayListAsOf
import dev.healthlog.android.services.AuthenticatedSessionLease
import dev.healthlog.android.services.AuthenticatedSessionLeaseRegistry
import dev.healthlog.android.services.HLLog
import dev.healthlog.android.services.MedicationReminderCompletion
import dev.healthlog.android.util.HLClock
import dev.healthlog.android.util.HLError
import dev.healthlog.android.util.OwnedReloadWait
import dev.healthlog.android.util.StoreEffectDiagnostics
import dev.healthlog.android.util.Task
import dev.healthlog.android.util.UserDefaults
import dev.healthlog.android.util.addingTimeInterval
import dev.healthlog.android.util.timeIntervalSince
import dev.healthlog.android.widgetshared.ExternalTakeLog
import dev.healthlog.android.widgetshared.ResolvedDoseLedger
import java.time.Instant
import java.time.ZoneId
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.takeWhile
import kotlinx.coroutines.launch
import kotlinx.coroutines.supervisorScope

/** The medications, today's doses and how regularly they are taken. Stored answers first, then the server's. */
class MedicationsStore(
    internal val repo: MedicationsRepository,
    internal val swr: SWRCoordinator? = null,
    /** Null: nothing can be undone. */
    internal val undoCoordinator: UndoCoordinator? = null,
    /** The doses resolved on this device, shared with everything that shows one. */
    internal val resolvedDoseLedger: ResolvedDoseLedger = ResolvedDoseLedger(url = null),
    capabilityDefaults: UserDefaults = UserDefaults.standard,
    /** The doses taken from a notification. */
    internal val externalTakeLog: ExternalTakeLog = ExternalTakeLog(url = null),
) : LogoutClearable {
    var medications: List<Medication> by mutableStateOf(emptyList())
        internal set

    /** Until then an empty list means nothing. */
    var hasLoadedMedications by mutableStateOf(false)
        internal set

    /** The list is empty by what is stored alone. The server has not said so in this process. */
    internal var isEmptyUnconfirmed = false
    var todayIntakes: List<MedicationIntake> by mutableStateOf(emptyList())
        internal set
    var compliance: List<ComplianceDay> by mutableStateOf(emptyList())
        private set

    /** The saved order of the list. */
    var listLayout: MedicationListLayout by mutableStateOf(MedicationListLayout.default)
        internal set

    /** By the id of the medication. Read [cardComplianceSnapshot]. */
    var complianceCardSnapshots: Map<String, ComplianceCardSnapshot> by mutableStateOf(emptyMap())
        internal set
    var isLoading by mutableStateOf(false)
        private set

    /** The same refusal once more is a new one: a page that has shown the first has to show the second. */
    var error: HLError? by mutableStateOf<HLError?>(null, referentialEqualityPolicy())
        internal set

    /** Counts the refusals of writes that waited. An open page of a medication watches it. */
    var refusedFromQueue by mutableIntStateOf(0)
        internal set
    var isShowingStaleCache by mutableStateOf(false)
        private set

    /** Whether the doses on screen are known to be right, see [DoseStateConfirmation]. */
    var doseConfirmation by mutableStateOf(DoseStateConfirmation())
        internal set

    /** Last evening's doses, for the hours in which they can still be taken, see [openDosesOverMidnight]. */
    internal var dayBefore: DayBefore? by mutableStateOf(null)

    /** Every local change moves it on. An answer that was under way then is older and dropped. */
    internal var mutationGeneration = 0L

    // An owner of its own until `AppContainer` binds the one of the account.
    internal var authenticatedSessionRegistry = AuthenticatedSessionLeaseRegistry()
    internal var authenticatedSessionOwnerProvider: () -> String? = { "_anonymous" }
    internal var ownsAuthenticatedSessionRegistry = true
    internal var medicationsFanoutTask: Job? = null

    /** The marks under way, by the row they are for, see [claimMark]. */
    internal var runningMarks: Map<String, RunningMark> by mutableStateOf(emptyMap())
    internal var complianceRefreshTask: Job? = null
    internal var inFlightComplianceFetchIDs: Set<String> = emptySet()
    internal var lastComplianceFanoutIDs: Set<String> = emptySet()
    internal var lastComplianceFanoutAt: Instant? = null
    internal var failedComplianceFetchIDs: Set<String> by mutableStateOf(emptySet())
    private var lastForegroundLoadAt: Instant? = null

    /** Belongs to the store and not to who asked, so nobody's deadline cancels it. */
    internal var foregroundRevalidationTask: Job? = null

    /** Counts the answers of the server for today. */
    internal var freshTodayIntakesDeliveries = 0L
    internal var foregroundRevalidationGeneration = 0L
    internal var lastFreshTodayIntakesAt: Instant? = null
    internal val contract = MedicationContractState(capabilityDefaults)

    /** When the app comes to the front. At most once in [foregroundRevalidateThrottle] seconds. */
    suspend fun loadOnForeground(now: Instant = HLClock.now()) {
        OwnedReloadWait.untilDoneOrCancelled(startForegroundRevalidation(now) ?: return)
    }

    /** Null when the last one is too recent. */
    fun startForegroundRevalidation(now: Instant = HLClock.now()): Job? {
        foregroundRevalidationTask?.let { return it }
        if (!shouldRunForegroundLoad(now)) return null
        val deliveriesBefore = freshTodayIntakesDeliveries
        foregroundRevalidationGeneration += 1
        val generation = foregroundRevalidationGeneration
        return Task {
            load(force = true)
            // Signed out meanwhile: another one may run already.
            if (foregroundRevalidationGeneration != generation) return@Task
            if (freshTodayIntakesDeliveries != deliveriesBefore) lastForegroundLoadAt = now
            foregroundRevalidationTask = null
            offerUndoForExternalTake()
        }.also { foregroundRevalidationTask = it }
    }

    internal fun shouldRunForegroundLoad(now: Instant): Boolean {
        val last = lastForegroundLoadAt ?: return true
        return now.timeIntervalSince(last) >= foregroundRevalidateThrottle
    }

    internal fun recordForegroundLoad(at: Instant) {
        lastForegroundLoadAt = at
    }

    /** The zone of the account. Today begins and ends in it, wherever the phone is. */
    var profileTimeZoneProvider: () -> ZoneId = { HLClock.zone() }
    val profileTimeZone: ZoneId
        get() = profileTimeZoneProvider()

    /** False: the server lists every dose of today itself and nothing is added here. */
    var derivedIntakeSynthesisEnabledProvider: () -> Boolean = { true }
    internal val todayIntakesKey: CacheKey
        get() = CacheKey.MedicationsTodayIntakes(day = MedicationDayKey.string(timeZone = profileTimeZone))
    internal val dashboardSummaryKey: CacheKey
        get() = CacheKey.DashboardSummary(day = MedicationDayKey.string(timeZone = profileTimeZone))

    /** The doses changed. Badge, widget and reminders hang on it. */
    var onIntakesDidChange: (() -> Unit)? = null

    /** Before [onIntakesDidChange]: the dose of this slot is open again. */
    internal var onDoseTakenBack: ((MedicationReminderCompletion.ResolvedSlot) -> Unit)? = null

    /** The medications changed. The reminders of the phone are planned from it. */
    var onMedicationsDidChange: ((List<Medication>) -> Unit)? = null

    init {
        authenticatedSessionRegistry.activate(ownerID = "_anonymous")
    }

    // MARK: - In-flight mark guard

    /** True while a mark for this row waits for its answer. The buttons of the row do nothing then. */
    fun isMarking(intakeId: String): Boolean = intakeId in runningMarks

    /** [force] asks the server although a fresh answer is stored. */
    suspend fun load(force: Boolean = false, intent: RefreshIntent = RefreshIntent.system) {
        val sessionLease = captureAuthenticatedSessionLease()
        if (sessionLease == null) {
            StoreEffectDiagnostics.recordRefusal(StoreEffectDiagnostics.Refusal.leaseUnavailable, StoreEffectDiagnostics.Store.medications)
            return
        }
        try {
            if (swr == null) loadDirect(sessionLease) else load(swr, force, intent, sessionLease)
        } finally {
            // No way out leaves the list loading.
            if (sessionLease.ownsRegistryGeneration) {
                if (isLoading) {
                    StoreEffectDiagnostics.recordRefusal(
                        StoreEffectDiagnostics.Refusal.loadInterrupted, StoreEffectDiagnostics.Store.medications,
                    )
                }
                isLoading = false
            }
        }
    }

    private suspend fun load(swr: SWRCoordinator, force: Boolean, intent: RefreshIntent, sessionLease: AuthenticatedSessionLease) {
        val loadGeneration = mutationGeneration
        val day = accountDayKey
        beginDoseHoldIfUnknown()
        adoptDayBefore(swr)
        noteWaitingExtraTakes()
        coroutineScope {
            launch {
                consumeMeds(
                    swr.observe<List<Medication>>(CacheKey.MedicationsList, force, intent) { repo.list() }, loadGeneration, sessionLease,
                )
            }
            launch {
                consumeIntakes(
                    swr.observe<List<MedicationIntake>>(todayIntakesKey, force, intent) { repo.todayIntakes() }, day, loadGeneration, sessionLease,
                )
            }
            launch {
                consumeCompliance(
                    swr.observe<List<ComplianceDay>>(CacheKey.MedicationsCompliance(days = complianceDaysWindow)) {
                        repo.compliance(days = complianceDaysWindow)
                    },
                    sessionLease,
                )
            }
            launch { fetchListLayoutAndThresholds(sessionLease) }
        }
        if (!authenticatedEffectIsCurrent(sessionLease)) {
            StoreEffectDiagnostics.recordRefusal(StoreEffectDiagnostics.Refusal.leaseRetired, StoreEffectDiagnostics.Store.medications)
            return
        }
        refreshAllCardComplianceSnapshotsThrottled(sessionLease = sessionLease)
        settleToday()
        recheckDayBefore()
    }

    /** Without a cache, in tests. */
    private suspend fun loadDirect(sessionLease: AuthenticatedSessionLease) {
        if (!authenticatedEffectIsCurrent(sessionLease)) return
        isLoading = true
        error = contract.refusal
        val day = accountDayKey
        try {
            // Each answer counts for itself: one that fails does not take back what came before it.
            supervisorScope {
                val meds = async { repo.list() }
                val today = async { repo.todayIntakes() }
                val comp = async { repo.compliance(days = complianceDaysWindow) }
                val fetched = meds.await()
                sessionLease.requireCurrent()
                medications = preservingLocalArchivedAt(fetched)
                dropAnsweredReopenings()
                hasLoadedMedications = true
                val fetchedToday = today.await()
                sessionLease.requireCurrent()
                val freshAt = HLClock.now()
                val listAsOf = repo.todayListAsOf(matching = fetchedToday)
                sessionLease.requireCurrent()
                keepDayBefore(freshAt)
                contract.todayListAsOf = listAsOf
                contract.todayListDay = day
                todayIntakes = foldingResolvedDoses(
                    knownDoses(), into = fetchedToday, asOf = ledgerCutoff(freshAt),
                    listAsOf = listAsOf, reopenings = resolvedDoseLedger.reopenings(),
                )
                freshTodayIntakesDeliveries += 1
                lastFreshTodayIntakesAt = freshAt
                noteFreshTodayIntakes(now = freshAt, listAsOf = listAsOf)
                val fetchedCompliance = comp.await()
                sessionLease.requireCurrent()
                compliance = fetchedCompliance
            }
            fetchListLayout(sessionLease)
            sessionLease.requireCurrent()
            reconcileSpeziSchedulerIfAvailable()
            refreshAllCardComplianceSnapshots(sessionLease)
            recheckDayBefore()
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (failure: Exception) {
            if (authenticatedEffectIsCurrent(sessionLease)) error = failure.asHLError()
        }
    }

    private suspend fun consumeMeds(stream: Flow<SWRState<List<Medication>>>, loadGeneration: Long, sessionLease: AuthenticatedSessionLease) {
        stream.takeWhile {
            authenticatedEffectIsCurrent(sessionLease).also { current ->
                if (!current) {
                    StoreEffectDiagnostics.recordRefusal(
                        StoreEffectDiagnostics.Refusal.leaseRetired, StoreEffectDiagnostics.Store.medications,
                    )
                }
            }
        }.collect { state ->
            // Something changed here since: this answer is older than the change.
            val superseded = mutationGeneration != loadGeneration
            when (state) {
                is SWRState.Empty -> {
                    isLoading = true
                    error = contract.refusal
                }
                is SWRState.Cached -> {
                    isLoading = false
                    if (superseded) return@collect
                    show(state.value, isStale = true)
                    reconcileSpeziSchedulerIfAvailable()
                }
                is SWRState.Fresh -> {
                    isLoading = false
                    error = contract.refusal
                    if (superseded) return@collect
                    show(state.value, isStale = false)
                    reconcileSpeziSchedulerIfAvailable()
                    medicationsFanoutTask?.cancel()
                    medicationsFanoutTask = Task { refreshAllCardComplianceSnapshotsThrottled(sessionLease = sessionLease) }
                }
                is SWRState.Failed -> {
                    val lastKnown = state.lastKnown
                    when {
                        superseded -> Unit
                        lastKnown != null -> show(lastKnown, isStale = true)
                        state.error.deniesData -> dropDeniedList()
                        // The server is broken. What the page has stays, and it says that it is old.
                        else -> isShowingStaleCache = hasLoadedMedications
                    }
                    isLoading = false
                    error = state.error
                }
            }
        }
    }

    /** No list is loaded any more, which is not an empty list: the reminders of this phone stay as they are. */
    private fun dropDeniedList() {
        medications = emptyList()
        hasLoadedMedications = false
        isShowingStaleCache = false
        isEmptyUnconfirmed = false
    }

    private fun show(rows: List<Medication>, isStale: Boolean) {
        medications = preservingLocalArchivedAt(rows)
        dropAnsweredReopenings()
        hasLoadedMedications = true
        isShowingStaleCache = isStale
        isEmptyUnconfirmed = isStale && rows.isEmpty()
    }

    /**
     * The name is the one of iOS, which plans with Spezi. Here it tells
     * [onMedicationsDidChange], where LocalReminderFeed plans.
     */
    internal fun reconcileSpeziSchedulerIfAvailable() {
        onMedicationsDidChange?.invoke(medications)
    }

    private suspend fun consumeIntakes(
        stream: Flow<SWRState<List<MedicationIntake>>>,
        /** The day of the account the list was asked for. */
        day: String,
        loadGeneration: Long,
        sessionLease: AuthenticatedSessionLease,
    ) {
        var stored: List<MedicationIntake>? = null
        stream.takeWhile { authenticatedEffectIsCurrent(sessionLease) }.collect { state ->
            when (state) {
                is SWRState.Empty -> Unit
                is SWRState.Cached -> {
                    stored = state.value
                    val cachedAt = HLClock.now().addingTimeInterval(-state.age)
                    val listAsOf = repo.todayListAsOf(matching = state.value)
                    if (!authenticatedEffectIsCurrent(sessionLease) || !acceptsCachedTodayIntakes(cachedAt)) return@collect
                    val current = noteCachedTodayIntakes(cachedAt)
                    applyTodayIntakes(state.value, loadGeneration, asOf = cachedAt, listAsOf = listAsOf, notify = current, day = day)
                }
                is SWRState.Fresh -> {
                    val freshAt = HLClock.now()
                    val listAsOf = repo.todayListAsOf(matching = state.value)
                    if (!authenticatedEffectIsCurrent(sessionLease)) return@collect
                    // Counted in any case: the server answered.
                    freshTodayIntakesDeliveries += 1
                    lastFreshTodayIntakesAt = freshAt
                    if (applyFreshTodayIntakes(state.value, loadGeneration, freshAt, listAsOf, day)) {
                        onIntakesDidChange?.invoke()
                    } else {
                        contract.droppedTodayAnswer = true
                    }
                }
                is SWRState.Failed -> if (state.error.deniesData) {
                    todayIntakes = emptyList()
                    lastFreshTodayIntakesAt = null
                } else {
                    // The page says since when the doses are known, so a broken server takes none of them away.
                    stored?.let { applyTodayIntakes(it, loadGeneration, asOf = doseConfirmation.asOf, notify = true, day = day) }
                }
            }
        }
        noteTodayIntakesStreamEnded()
    }

    private suspend fun consumeCompliance(stream: Flow<SWRState<List<ComplianceDay>>>, sessionLease: AuthenticatedSessionLease) {
        stream.takeWhile { authenticatedEffectIsCurrent(sessionLease) }.collect { state ->
            when (state) {
                is SWRState.Empty -> Unit
                is SWRState.Cached -> compliance = state.value
                is SWRState.Fresh -> compliance = state.value
                is SWRState.Failed -> {
                    state.lastKnown?.let { compliance = it }
                    if (state.error.deniesData) compliance = emptyList()
                }
            }
        }
    }

    /** The two rates of one card. A failure leaves what is there. */
    suspend fun refreshCardComplianceSnapshot(`for`: String) {
        refreshCardComplianceSnapshot(`for`, sessionLease = captureAuthenticatedSessionLease() ?: return)
    }

    internal suspend fun refreshCardComplianceSnapshot(`for`: String, sessionLease: AuthenticatedSessionLease) {
        if (!authenticatedEffectIsCurrent(sessionLease) || `for` in inFlightComplianceFetchIDs) return
        inFlightComplianceFetchIDs = inFlightComplianceFetchIDs + `for`
        try {
            val payload = repo.compliance(medicationID = `for`)
            sessionLease.requireCurrent()
            complianceCardSnapshots = complianceCardSnapshots + (`for` to ComplianceCardSnapshot(payload))
            failedComplianceFetchIDs = failedComplianceFetchIDs - `for`
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (_: Exception) {
            if (!authenticatedEffectIsCurrent(sessionLease)) return
            // Then the card may say that nobody knows, and not wait for ever.
            failedComplianceFetchIDs = failedComplianceFetchIDs + `for`
            HLLog.api.debug("card-compliance fetch failed")
        } finally {
            inFlightComplianceFetchIDs = inFlightComplianceFetchIDs - `for`
        }
    }

    /** All cards in one request. Answers the ids it covered. */
    internal suspend fun refreshCardComplianceViaBatch(sessionLease: AuthenticatedSessionLease): Set<String> {
        if (!authenticatedEffectIsCurrent(sessionLease)) return emptySet()
        return try {
            val entries = repo.complianceSummary()
            sessionLease.requireCurrent()
            val ids = entries.map { it.medicationId }.toSet()
            complianceCardSnapshots = complianceCardSnapshots + entries.map { it.medicationId to ComplianceCardSnapshot(it) }
            failedComplianceFetchIDs = failedComplianceFetchIDs - ids
            ids
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (_: Exception) {
            // Card by card then.
            emptySet()
        }
    }

    override fun clearOnLogout() {
        rotateOwnedAuthenticatedSessionBoundary()
        resetFreshness()
        resetDoseConfirmation()
        medications = emptyList()
        hasLoadedMedications = false
        isEmptyUnconfirmed = false
        todayIntakes = emptyList()
        compliance = emptyList()
        // iOS keeps these two for the next account.
        listLayout = MedicationListLayout.default
        lastComplianceFanoutIDs = emptySet()
        lastComplianceFanoutAt = null
        complianceCardSnapshots = emptyMap()
        failedComplianceFetchIDs = emptySet()
        error = null
        refusedFromQueue = 0
        isLoading = false
        isShowingStaleCache = false
        runningMarks.keys.toList().forEach { endMark(it) }
        complianceRefreshTask?.cancel()
        complianceRefreshTask = null
        medicationsFanoutTask?.cancel()
        medicationsFanoutTask = null
        foregroundRevalidationTask?.cancel()
        foregroundRevalidationTask = null
        foregroundRevalidationGeneration += 1
        lastForegroundLoadAt = null
        lastFreshTodayIntakesAt = null
        // An empty list takes the reminders of the last account away.
        reconcileSpeziSchedulerIfAvailable()
    }

    // MARK: - Types that Swift declares in the extensions of the store

    /** What became of a write. From `MedicationsStore+CRUD.swift`. */
    sealed interface WriteOutcome {
        data object Success : WriteOutcome

        /** It waits in the outbox, and the page shows it as done. */
        data object Queued : WriteOutcome
        data class Failed(val error: HLError) : WriteOutcome

        /** Otherwise there is nothing to undo. */
        val didLand: Boolean
            get() = this !is Failed
    }

    /** The adherence of one card. From `MedicationsStore+CardCompliance.swift`. */
    data class ComplianceCardSnapshot(
        /** 0 to 100. Null without a plan. */
        val rate7: Int?,
        val rate30: Int?,
        /** The windows the server chose for this plan: 7 and 30 days, or 30 and 90. */
        val displayShortDays: Int? = null,
        val displayShortRate: Int? = null,
        val displayLongDays: Int? = null,
        val displayLongRate: Int? = null,
        /** False: the rates are placeholders. */
        val applicable: Boolean = true,
        val notApplicableReason: ComplianceNotApplicableReason? = null,
        /** Asked, and no answer. The card says so instead of a number of its own. */
        val serverUnavailable: Boolean = false,
        val currentDose: ComplianceCurrentDose? = null,
    ) {
        internal constructor(payload: MedicationCompliancePayload) : this(
            rate7 = payload.compliance7.rate,
            rate30 = payload.compliance30.rate,
            displayShortDays = payload.complianceDisplay?.shortDays,
            displayShortRate = payload.complianceDisplay?.short?.rate,
            displayLongDays = payload.complianceDisplay?.longDays,
            displayLongRate = payload.complianceDisplay?.long?.rate,
            applicable = payload.isApplicable,
            notApplicableReason = payload.notApplicableReason,
            currentDose = payload.complianceDisplay?.currentDose,
        )

        internal constructor(entry: MedicationComplianceSummaryEntry) : this(
            rate7 = entry.compliance7.rate,
            rate30 = entry.compliance30.rate,
            displayShortDays = entry.complianceDisplay?.shortDays,
            displayShortRate = entry.complianceDisplay?.short?.rate,
            displayLongDays = entry.complianceDisplay?.longDays,
            displayLongRate = entry.complianceDisplay?.long?.rate,
            applicable = entry.isApplicable,
            notApplicableReason = entry.notApplicableReason,
            currentDose = entry.complianceDisplay?.currentDose,
        )

        /** The rows of the card, none without a plan or an answer. */
        val displayRows: List<Row>
            get() {
                if (!applicable || serverUnavailable) return emptyList()
                if (displayShortDays != null && displayShortRate != null && displayLongDays != null && displayLongRate != null) {
                    return listOf(Row(displayShortDays, displayShortRate), Row(displayLongDays, displayLongRate))
                }
                return listOfNotNull(rate7?.let { Row(7, it) }, rate30?.let { Row(30, it) })
            }

        /** The one row of the list: 30 days, which every plan has. */
        val listRow: Row?
            get() = displayRows.let { rows -> rows.firstOrNull { it.days == 30 } ?: rows.lastOrNull() }

        /** A tuple in Swift. */
        data class Row(val days: Int, val rate: Int)

        companion object {
            val unavailable = ComplianceCardSnapshot(rate7 = null, rate30 = null, serverUnavailable = true)
        }
    }

    /** A dose that was taken back, as far as the caller knows it. From `MedicationsStore+DeleteTruth.swift`. */
    internal data class IntakeTakenBack(
        val medicationId: String,
        val slotAt: Instant? = null,
        /** The row of the server. */
        val eventId: String? = null,
        /** The row this device showed meanwhile. */
        val optimisticRowId: String? = null,
        val writeKey: String? = null,
    )

    /** How a mark is taken back. From `MedicationsStore+IntakeUndoTypes.swift`. */
    data class IntakeMarkUndo(
        val kind: Kind,
        val medicationId: String,
        /** The undo names the dose by it and removes no other one. */
        val idempotencyKey: String? = null,
        val syncVersion: Int? = null,
        /** The row a mark of a row was answered with. A dose the server put on another slot has another one. */
        val serverRowID: String? = null,
        /** For a dose that waits: false when it certainly never left this device. */
        val mayHaveLanded: Boolean = true,
        /** What the mark said. The undo takes back that and nothing somebody has put in its place. */
        val sent: SeenIntake,
    ) {
        sealed interface Kind {
            data class RealIntake(val snapshot: MedicationIntake) : Kind
            data class Synthesized(
                val medicationId: String,
                val scheduledAt: Instant,
                val intakeId: String,
                val serverEventID: String?,
                val queuedOperationID: UUID?,
            ) : Kind
        }
    }

    /** What an undo of a dose without a row needs. From the same file. */
    internal data class SynthesizedMarkReceipt(
        val outcome: WriteOutcome,
        val serverEventID: String? = null,
        val queuedOperationID: UUID? = null,
        val idempotencyKey: String? = null,
        val syncVersion: Int? = null,
        val mayHaveLanded: Boolean = true,
        /** What went out. Null when nothing did. */
        val sent: SeenIntake? = null,
    )

    companion object {
        /** An answer that comes twice in a row asks for the cards once. */
        internal const val complianceFanoutThrottle = 30.0

        /** Requests at a time. */
        internal const val complianceFanoutConcurrency = 4

        /** 26 weeks, the longest span of the heatmap. */
        internal val complianceDaysWindow: Int = CacheKey.complianceWindowDays
    }
}

/** As the pages show a failure. */
internal fun Exception.asHLError(): HLError = this as? HLError ?: HLError.Unknown(toString())

// omitted: criticalAlarmFailureIDs, criticalAlarmFailureNames: one obstacle stands before every alarm here, see ReminderAccess
// omitted: criticalAlarmEnabledProvider, reconcileCriticalAlarms: a critical dose is one of the planned alarms, see DoseAlarmPlan
// omitted: beyondToday, beyondTodayLedger, localPlanningGate: LocalReminderFeed holds what only the reminders read
// omitted: onMedicationsListSettled: the search index of iOS
// omitted: _testForceSet, _testSetCriticalAlarmFailureIDs: tests go through the server
// omitted: wakeRemovesOnly: a wake in the background makes the whole plan anew
