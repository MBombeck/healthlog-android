package dev.healthlog.android.stores

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.healthlog.android.models.cycle.CycleCalendarResponse
import dev.healthlog.android.models.cycle.CycleCalendarWindow
import dev.healthlog.android.models.cycle.CycleCustomSymptomCreate
import dev.healthlog.android.models.cycle.CycleCustomSymptomDTO
import dev.healthlog.android.models.cycle.CycleCustomSymptomPatch
import dev.healthlog.android.models.cycle.CycleDayLogDTO
import dev.healthlog.android.models.cycle.CycleDayLogPatch
import dev.healthlog.android.models.cycle.CycleDayLogWrite
import dev.healthlog.android.models.cycle.CycleInsightsDTO
import dev.healthlog.android.models.cycle.CyclePeriodRequest
import dev.healthlog.android.models.cycle.CyclePredictionDTO
import dev.healthlog.android.models.cycle.CyclePredictionEngine
import dev.healthlog.android.models.cycle.CyclePredictionProvenance
import dev.healthlog.android.models.cycle.CyclePrefsPatch
import dev.healthlog.android.models.cycle.CycleProfileDTO
import dev.healthlog.android.models.cycle.CycleSecondarySymptom
import dev.healthlog.android.models.cycle.CycleStartNotice
import dev.healthlog.android.models.cycle.CycleStatsDTO
import dev.healthlog.android.models.cycle.CycleVerdictSnapshot
import dev.healthlog.android.models.cycle.MenstrualCycleDTO
import dev.healthlog.android.models.records.RecordPatchField
import dev.healthlog.android.repositories.CycleRepository
import dev.healthlog.android.repositories.isWaitingInQueue
import dev.healthlog.android.services.CycleGate
import dev.healthlog.android.services.LogSanitizer
import dev.healthlog.android.util.HLClock
import dev.healthlog.android.util.HLError
import dev.healthlog.android.util.characterCount
import dev.healthlog.android.util.localized
import dev.healthlog.android.util.trimmingWhitespacesAndNewlines
import dev.healthlog.android.util.tryOrNull
import java.time.Instant
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope

/** What became of "Delete all cycle data". */
sealed interface CyclePurgeState {
    data object Idle : CyclePurgeState
    data object Running : CyclePurgeState
    data object Done : CyclePurgeState
    data class Failed(val text: String) : CyclePurgeState
}

/** The calendar, the cycles and what is forecast. While the cycle is off it asks for nothing and writes nothing. */
class CycleStore(
    /** For the extensions in the files beside this one. */
    internal val repository: CycleRepository,
    private val gate: CycleGate,
    private val availability: BackendAvailability? = null,
) : LogoutClearable {
    var calendar: CycleCalendarResponse? by mutableStateOf(null)
        private set

    /** Null for the current month. */
    var shownMonth: Instant? by mutableStateOf(null)
        private set
    var loadedWindow: CycleCalendarWindow? by mutableStateOf(null)
        private set
    var cycles: List<MenstrualCycleDTO> by mutableStateOf(emptyList())
        private set
    var stats: CycleStatsDTO? by mutableStateOf(null)
        private set
    var profile: CycleProfileDTO? by mutableStateOf(null)
        private set
    var customSymptoms: List<CycleCustomSymptomDTO> by mutableStateOf(emptyList())
        private set
    var customSymptomsError: String? by mutableStateOf(null)
        private set
    var isLoadingCustomSymptoms by mutableStateOf(false)
        private set
    private var hasLoadedCustomSymptoms = false
    var insights: CycleInsightsDTO? by mutableStateOf(null)
        private set
    var insightsError: String? by mutableStateOf(null)
        private set
    var isLoadingInsights by mutableStateOf(false)
        private set
    private var hasAttemptedInsights = false

    /** Where the person stands, and when the server said so. */
    var verdict: CycleVerdictSnapshot? by mutableStateOf(null)
        private set

    /** It is the stored one: the page names its age. */
    var verdictIsRestored by mutableStateOf(false)
        private set
    var prediction: CyclePredictionDTO? by mutableStateOf(null)
        private set
    var predictionProvenance: CyclePredictionProvenance? by mutableStateOf(null)
        private set
    var offlinePrediction: CyclePredictionEngine.Prediction? by mutableStateOf(null)
        private set

    /** Days somebody said about that no period began there. */
    var flowReconciliationDeclined: Set<String> by mutableStateOf(emptySet())
        private set
    var isLoading by mutableStateOf(false)
        private set

    /** The server says the cycle is off for this account. */
    var isDisabled by mutableStateOf(false)
        private set
    var lastError: String? by mutableStateOf(null)
        private set
    var lastSaveSucceeded by mutableStateOf(false)
        private set
    var startNotice: CycleStartNotice? by mutableStateOf(null)
        internal set

    var purgeState: CyclePurgeState by mutableStateOf(CyclePurgeState.Idle)
        private set

    /** Nobody knows whether everything was deleted, and entries from before are held for that. */
    var isPurgeUnsettled by mutableStateOf(false)
        private set

    override fun clearOnLogout() {
        resetInMemoryState()
        purgeState = CyclePurgeState.Idle
        isPurgeUnsettled = false
    }

    private fun resetInMemoryState() {
        dropWhatIsShown()
        shownMonth = null
        flowReconciliationDeclined = emptySet()
        customSymptoms = emptyList()
        customSymptomsError = null
        isLoadingCustomSymptoms = false
        insights = null
        hasLoadedCustomSymptoms = false
        insightsError = null
        isLoadingInsights = false
        hasAttemptedInsights = false
        isLoading = false
        isDisabled = false
        lastError = null
        lastSaveSucceeded = false
        startNotice = null
    }

    // MARK: - Writes

    /** True also when the day waits in the outbox. */
    suspend fun saveDayLog(write: CycleDayLogWrite): Boolean = writing {
        repository.logDayLog(write)
        lastSaveSucceeded = true
        load()
    }

    suspend fun setPeriod(request: CyclePeriodRequest): Boolean = writing {
        startNotice = CycleStartNotice.merged(repository.period(request), requestedDate = request.date)
        lastSaveSucceeded = true
        load()
    }

    /** One write that may wait. */
    private suspend fun writing(send: suspend () -> Unit): Boolean {
        if (!gate.isCycleTrackingAvailable) return false
        lastError = null
        try {
            send()
            return true
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (error: Exception) {
            if ((error as? HLError)?.shouldPersistToOutbox == true) {
                lastSaveSucceeded = true
                return true
            }
            note(error)
            return false
        }
    }

    /**
     * The sheet as a whole: first where the period begins or ends, then the
     * day. A refused period stops it, because the day alone would say something
     * else than was meant.
     */
    suspend fun commitCapture(
        dayLog: CycleDayLogWrite,
        period: CyclePeriodRequest?,
        existingID: String? = null,
        patch: CycleDayLogPatch? = null,
    ): Boolean {
        if (!gate.isCycleTrackingAvailable) return false
        lastError = null
        startNotice = null
        var enqueuedOffline = false
        var periodStored = false
        if (period != null) {
            try {
                startNotice = CycleStartNotice.merged(repository.period(period), requestedDate = period.date)
                periodStored = true
            } catch (cancellation: CancellationException) {
                throw cancellation
            } catch (error: Exception) {
                if ((error as? HLError)?.shouldPersistToOutbox != true) {
                    note(error)
                    return false
                }
                enqueuedOffline = true
            }
        }
        try {
            if (existingID != null && patch != null) updateDayLogNotingStarts(existingID, patch) else repository.logDayLog(dayLog)
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (error: Exception) {
            // A change of a day waits in the queue like a new one. iOS 1.7 calls it lost and sends it later.
            if (!error.isWaitingInQueue) {
                if (periodStored) load()
                note(error)
                return false
            }
            enqueuedOffline = true
        }
        lastSaveSucceeded = true
        if (!enqueuedOffline || periodStored) load()
        return true
    }

    fun clearSaveConfirmation() {
        lastSaveSucceeded = false
    }

    suspend fun dayLog(date: String): CycleDayLogDTO? = tryOrNull { loadDayLog(date) }

    /** Throws when it cannot be read: an empty form over a day that has something would overwrite it. */
    suspend fun loadDayLog(date: String): CycleDayLogDTO? {
        if (!gate.isCycleTrackingAvailable) return null
        try {
            return repository.dayLog(date)
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (error: Exception) {
            note(error)
            throw error
        }
    }

    suspend fun loadCustomSymptoms() {
        if (!gate.isCycleTrackingAvailable || isLoadingCustomSymptoms || hasLoadedCustomSymptoms) return
        isLoadingCustomSymptoms = true
        customSymptomsError = null
        try {
            customSymptoms = repository.customSymptoms()
            hasLoadedCustomSymptoms = true
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (error: Exception) {
            customSymptomsError = redacted(error)
        } finally {
            isLoadingCustomSymptoms = false
        }
    }

    suspend fun createCustomSymptom(label: String, icon: String? = null): CycleCustomSymptomDTO? {
        if (!gate.isCycleTrackingAvailable) return null
        val trimmed = label.trimmingWhitespacesAndNewlines()
        if (trimmed.characterCount !in 1..40) {
            customSymptomsError = localized("cycle.custom.error.invalid")
            return null
        }
        customSymptomsError = null
        return try {
            repository.createCustomSymptom(CycleCustomSymptomCreate(label = trimmed, icon = icon)).also { customSymptoms = customSymptoms + it }
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (error: Exception) {
            customSymptomsError = redacted(error)
            null
        }
    }

    suspend fun updateCustomSymptom(key: String, label: String, icon: RecordPatchField<String> = RecordPatchField.Unchanged): Boolean {
        val trimmed = label.trimmingWhitespacesAndNewlines()
        if (!gate.isCycleTrackingAvailable || trimmed.characterCount !in 1..40) {
            customSymptomsError = localized("cycle.custom.error.invalid")
            return false
        }
        customSymptomsError = null
        return changeSymptoms {
            val updated = repository.updateCustomSymptom(key, CycleCustomSymptomPatch(label = trimmed, icon = icon))
            customSymptoms = customSymptoms.map { if (it.key == key) updated else it }
        }
    }

    suspend fun softDeleteCustomSymptom(key: String): Boolean {
        if (!gate.isCycleTrackingAvailable) return false
        customSymptomsError = null
        return changeSymptoms {
            repository.softDeleteCustomSymptom(key)
            customSymptoms = customSymptoms.filter { it.key != key }
        }
    }

    private suspend fun changeSymptoms(send: suspend () -> Unit): Boolean = try {
        send()
        true
    } catch (cancellation: CancellationException) {
        throw cancellation
    } catch (error: Exception) {
        customSymptomsError = redacted(error)
        false
    }

    /** Once, unless [force]: the server calculates long for it. */
    suspend fun loadInsights(force: Boolean = false) {
        if (!gate.isCycleTrackingAvailable || isLoadingInsights) return
        if (hasAttemptedInsights && !force) return
        hasAttemptedInsights = true
        isLoadingInsights = true
        insightsError = null
        try {
            if (force) repository.invalidateInsights()
            insights = repository.insights()
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (error: Exception) {
            insights = null
            insightsError = redacted(error)
        } finally {
            isLoadingInsights = false
        }
    }

    suspend fun updatePreferences(patch: CyclePrefsPatch): Boolean {
        if (!gate.isCycleTrackingAvailable) return false
        lastError = null
        return try {
            profile = repository.updatePrefs(patch)
            true
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (error: Exception) {
            note(error)
            false
        }
    }

    /** Shown at once, taken back when the server refuses. */
    suspend fun updateSecondarySymptom(value: CycleSecondarySymptom): Boolean {
        if (!gate.isCycleTrackingAvailable) return false
        lastError = null
        val previous = profile
        profile = previous?.withSecondarySymptom(value.rawValue)
        return try {
            profile = repository.updatePrefs(CyclePrefsPatch(secondarySymptom = value))
            true
        } catch (cancellation: CancellationException) {
            profile = previous
            throw cancellation
        } catch (error: Exception) {
            profile = previous
            note(error)
            false
        }
    }

    /** For the page with the button, each time it opens. */
    fun showPurge() {
        if (purgeState == CyclePurgeState.Running) return
        if (purgeState == CyclePurgeState.Done) purgeState = CyclePurgeState.Idle
        isPurgeUnsettled = repository.isPurgeUnsettled
    }

    /** Everything about the cycle, on the server and here. Also while the cycle is off: what was noted before is still there. */
    suspend fun purgeAll(): Boolean {
        if (purgeState == CyclePurgeState.Running) return false
        purgeState = CyclePurgeState.Running
        var outcome: CyclePurgeState = CyclePurgeState.Idle
        try {
            repository.purgeAll()
            outcome = CyclePurgeState.Done
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (error: Exception) {
            note(error)
            val isRefusal = error is HLError.Server && !error.fromElsewhere && error.status in 400..499 || error is HLError.ModuleDisabled
            outcome = CyclePurgeState.Failed(if (isRefusal) HLError.userFacingText(error) else localized("settings.cycle.purge.failed"))
        } finally {
            isPurgeUnsettled = repository.isPurgeUnsettled
            purgeState = outcome
        }
        if (outcome == CyclePurgeState.Done || isPurgeUnsettled) {
            resetInMemoryState()
            load()
        }
        return outcome == CyclePurgeState.Done
    }

    /** After a wipe without an answer: the person wants the held entries sent. */
    suspend fun keepWaitingEntries() {
        repository.keepWaitingEntries()
        isPurgeUnsettled = false
        purgeState = CyclePurgeState.Idle
    }

    /** Without a network the last verdict stands, and the forecast is calculated here. */
    suspend fun load(window: CycleCalendarWindow? = null, cyclesLimit: Int = 24) {
        if (!gate.isCycleTrackingAvailable) return
        // Also after a save the shown month stays.
        val wanted = window ?: shownMonth?.let { CycleCalendarWindow.covering(month = it, timeZone = HLClock.zone()) } ?: CycleCalendarWindow.default
        isLoading = true
        try {
            if (availability?.isReachable == false) {
                restoreStoredVerdict()
                computeOfflinePrediction()
                return
            }
            coroutineScope {
                val cal = async { repository.calendar(from = wanted.from, to = wanted.to, dayAnchor = wanted.dayAnchor) }
                val list = async { repository.cycles(limit = cyclesLimit) }
                val prof = async { repository.profile() }
                val answer = cal.await()
                val listed = list.await()
                val person = prof.await()
                calendar = answer
                loadedWindow = wanted
                cycles = listed.cycles
                stats = listed.stats
                profile = person
                isDisabled = false
                lastError = null
                applyServerVerdict(answer.verdict, generatedAt = answer.generatedAt)
                if (answer.prediction != null) {
                    prediction = answer.prediction
                    predictionProvenance = CyclePredictionProvenance.server
                    offlinePrediction = null
                } else {
                    // The server has none yet: the priors of the device stand in, and the page says so.
                    computeOfflinePrediction(replacingServerForecast = true)
                }
            }
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (error: Exception) {
            if ((error as? HLError)?.deniesData == true) {
                dropWhatIsShown()
                repository.forgetVerdict()
                isDisabled = CycleRepository.isCycleDisabled(error)
                lastError = if (isDisabled) null else redacted(error)
            } else {
                lastError = redacted(error)
                restoreStoredVerdict()
                computeOfflinePrediction()
            }
        } finally {
            isLoading = false
        }
    }

    private fun dropWhatIsShown() {
        calendar = null
        loadedWindow = null
        cycles = emptyList()
        stats = null
        profile = null
        prediction = null
        predictionProvenance = null
        offlinePrediction = null
        verdict = null
        verdictIsRestored = false
    }

    /** Turns the calendar to [month] and reads it when it is not there. */
    suspend fun showMonth(month: Instant) {
        shownMonth = month
        val target = CycleCalendarWindow.covering(month = month, timeZone = HLClock.zone())
        val loaded = loadedWindow
        if (loaded == null || loaded.from > target.from || loaded.to < target.to) load(window = target)
    }

    // MARK: - For the extensions

    internal fun publishVerdict(snapshot: CycleVerdictSnapshot?, restored: Boolean) {
        verdict = snapshot
        verdictIsRestored = restored
    }

    internal fun publishOfflinePrediction(computed: CyclePredictionEngine.Prediction?, dto: CyclePredictionDTO?, provenance: CyclePredictionProvenance?) {
        offlinePrediction = computed
        prediction = dto
        predictionProvenance = provenance
    }

    /** Not asked again for this day. */
    fun declineFlowReconciliation(`for`: String) {
        flowReconciliationDeclined = flowReconciliationDeclined + `for`
    }

    private fun note(error: Exception) {
        if (CycleRepository.isCycleDisabled(error)) isDisabled = true
        lastError = redacted(error)
    }

    private fun redacted(error: Exception): String = LogSanitizer.redact(error.toString())
}
// omitted: healthKit, importerActive, refreshGateLifecycle, restartImporterAfterAuthorization, deactivateOnLogout: reading the cycle from the health data of the phone, with the sync module
// omitted: mirrorToHealth, isKnownCycleStartDay: writing it there, with the sync module
// omitted: userIDProvider: names the shelf of the import from the health data
